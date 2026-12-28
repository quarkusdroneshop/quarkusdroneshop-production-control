package io.quarkusdroneshop.production;

import io.quarkus.narayana.jta.QuarkusTransaction;
import io.quarkus.qute.Template;
import io.quarkusdroneshop.production.domain.Part;
import io.quarkusdroneshop.production.domain.RestockOrder;
import io.quarkusdroneshop.production.publish.Relay;
import jakarta.annotation.security.RolesAllowed;
import jakarta.inject.Inject;
import jakarta.ws.rs.BadRequestException;
import jakarta.ws.rs.Consumes;
import jakarta.ws.rs.FormParam;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.HeaderParam;
import jakarta.ws.rs.POST;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.PathParam;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.QueryParam;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.Response;
import java.net.URI;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import tools.jackson.databind.ObjectMapper;

/** 在庫と補充の画面。operator ロールが必要。 */
@Path("/")
@RolesAllowed("operator")
public class StockResource {

    /** これ以下は「残りわずか」。 */
    static final int LOW = 10;

    private static final DateTimeFormatter TIME =
            DateTimeFormatter.ofPattern("MM/dd HH:mm").withZone(ZoneId.of("Asia/Tokyo"));

    @Inject
    RestockService restocks;

    @Inject
    StockBoard stockBoard;

    @Inject
    Relay relay;

    @Inject
    Template stock;

    @Inject
    ObjectMapper mapper;

    public record Item(String id, String name, String image, Long quantity, String status, String label, int bar,
                       Integer restockSeconds) {
    }

    public record Order(String requestId, String time, String name, Long quantity, int requested, String note) {
    }

    @GET
    @Path("admin/stock")
    @Produces(MediaType.TEXT_HTML)
    public String page(@QueryParam("kind") String kind, @QueryParam("filter") String filter,
                       @QueryParam("q") String query, @QueryParam("sel") String selected,
                       @QueryParam("sent") String sent) {
        boolean machines = !"part".equals(kind);
        boolean shortOnly = "short".equals(filter);
        String q = query == null ? "" : query.strip();
        return QuarkusTransaction.requiringNew().call(() -> {
            List<Part> parts = Part.list("order by partId");
            List<Item> all = parts.stream()
                    .filter(p -> p.active && (machines ? "BASE".equals(p.category)
                            : !List.of("BASE", "FEE", "COLOR").contains(p.category)))
                    .map(p -> item(p, machines))
                    .toList();
            List<Item> items = all.stream()
                    .filter(i -> !shortOnly || "out".equals(i.status()) || "low".equals(i.status()))
                    .filter(i -> (i.name() + " " + i.id()).toLowerCase().contains(q.toLowerCase()))
                    // 残りの少ないものから。未受信は最後
                    .sorted(Comparator.comparingLong(i -> i.quantity() == null ? Long.MAX_VALUE : i.quantity()))
                    .toList();
            Item current = items.stream().filter(i -> i.id().equals(selected)).findFirst()
                    .orElse(items.isEmpty() ? null : items.get(0));
            Map<String, Part> byId = parts.stream().collect(Collectors.toMap(p -> p.partId, p -> p));
            List<Order> orders = RestockOrder.<RestockOrder>list("state = 'PENDING' order by requestedAt").stream()
                    .map(o -> order(o, byId))
                    .toList();
            return stock.data("css", AdminResource.CSS_VERSION)
                    .data("orders", orders)
                    .data("items", items)
                    .data("current", current)
                    .data("kind", machines ? "item" : "part")
                    .data("filter", shortOnly ? "short" : "all")
                    .data("q", q)
                    .data("sent", sent != null)
                    .render();
        });
    }

    private Item item(Part part, boolean machine) {
        String id = machine ? String.valueOf(mapper.readValue(part.attributes, Map.class)
                .getOrDefault("item", part.partId)) : part.partId;
        Long quantity = machine ? stockBoard.machine(id) : stockBoard.part(id);
        String status = quantity == null ? "unknown" : quantity <= 0 ? "out" : quantity <= LOW ? "low" : "ok";
        String label = Map.of("unknown", "未受信", "out", "在庫切れ", "low", "残りわずか", "ok", "十分").get(status);
        return new Item(id, part.name, AdminResource.image(part), quantity, status, label,
                quantity == null ? 0 : (int) Math.max(0, Math.min(100, quantity)),
                machine ? null : stockBoard.restockSeconds(id));
    }

    private Order order(RestockOrder order, Map<String, Part> parts) {
        Part part = parts.get(order.itemId);
        return new Order(order.requestId, TIME.format(order.requestedAt), part == null ? order.itemId : part.name,
                "ITEM".equals(order.kind) ? stockBoard.machine(order.itemId) : stockBoard.part(order.itemId),
                order.quantity, order.note);
    }

    @POST
    @Path("admin/restock-orders/{requestId}")
    @Consumes(MediaType.APPLICATION_FORM_URLENCODED)
    public Response decide(@PathParam("requestId") String requestId, @FormParam("decision") String decision,
                           @FormParam("quantity") Integer quantity, @HeaderParam("Sec-Fetch-Site") String site) {
        AdminResource.sameOrigin(site);
        if ("APPROVE".equals(decision) && quantity != null) {
            run(() -> restocks.approve(requestId, quantity, Instant.now()));
        } else if ("REJECT".equals(decision)) {
            run(() -> restocks.reject(requestId, Instant.now()));
        } else {
            throw new BadRequestException("decision と数が必要です");
        }
        return Response.seeOther(URI.create("/admin/stock?sent=1")).build();
    }

    @POST
    @Path("admin/stock/{kind}/{id}")
    @Consumes(MediaType.APPLICATION_FORM_URLENCODED)
    public Response restock(@PathParam("kind") String kind, @PathParam("id") String id,
                            @FormParam("quantity") Integer quantity,
                            @FormParam("restockSeconds") Integer restockSeconds,
                            @FormParam("action") String action, @HeaderParam("Sec-Fetch-Site") String site) {
        AdminResource.sameOrigin(site);
        boolean empty = "empty".equals(action);
        if (!empty && quantity == null) {
            throw new BadRequestException("補充後の残数を入れてください");
        }
        run(() -> restocks.restock("item".equals(kind) ? "ITEM" : "PART", id, empty ? 0 : quantity,
                empty ? null : restockSeconds, Instant.now()));
        // id は restock の中で英数字と _ だけに限っている
        return Response.seeOther(URI.create("/admin/stock?sent=1&kind=" + ("item".equals(kind) ? "item" : "part")
                + "&sel=" + id)).build();
    }

    private void run(Runnable action) {
        try {
            action.run();
        } catch (IllegalArgumentException | IllegalStateException e) {
            throw new BadRequestException(e.getMessage());
        }
        relay.flush();
    }
}
