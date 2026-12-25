package io.quarkusdroneshop.production;

import io.quarkus.narayana.jta.QuarkusTransaction;
import io.quarkus.qute.Template;
import io.quarkus.qute.TemplateInstance;
import io.quarkusdroneshop.production.domain.Approval;
import io.quarkusdroneshop.production.domain.Equipment;
import io.quarkusdroneshop.production.domain.Part;
import io.quarkusdroneshop.production.publish.Relay;
import jakarta.annotation.security.RolesAllowed;
import jakarta.inject.Inject;
import jakarta.ws.rs.BadRequestException;
import jakarta.ws.rs.Consumes;
import jakarta.ws.rs.ForbiddenException;
import jakarta.ws.rs.FormParam;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.HeaderParam;
import jakarta.ws.rs.POST;
import jakarta.ws.rs.PUT;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.PathParam;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.Response;
import tools.jackson.databind.ObjectMapper;

import java.math.BigDecimal;
import java.net.URI;
import java.time.Instant;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** 承認画面と、部品カタログの更新。operator ロールが必要。 */
@Path("/")
@RolesAllowed("operator")
public class AdminResource {

    @Inject
    ProductionEngine engine;

    @Inject
    Relay relay;

    @Inject
    Template admin;

    @Inject
    ObjectMapper mapper;

    @Inject
    Template matrix;

    @Inject
    StockBoard stockBoard;

    @Inject
    Template bom;

    public record BomLine(String partId, String name, String category, int count, String stock, String builds) {
    }

    public record BomTable(String item, List<BomLine> lines, String builds) {
    }

    /** 機材ごとの標準構成と、今の残数で作れる台数。 */
    @GET
    @Path("admin/bom")
    @Produces(MediaType.TEXT_HTML)
    public String bomPage() {
        return QuarkusTransaction.requiringNew().call(() -> {
            List<BomTable> tables = Part.<Part>list("category = 'BASE' order by partId").stream().map(base -> {
                Map<String, String> attributes = strings(base);
                List<BomLine> lines = new java.util.ArrayList<>();
                Long fewest = null;
                for (String entry : attributes.getOrDefault("bom", "").split(",")) {
                    if (entry.isBlank()) {
                        continue;
                    }
                    String[] pair = entry.trim().split(":");
                    int count = Integer.parseInt(pair[1]);
                    Part part = Part.findById(pair[0]);
                    Long stock = stockBoard.part(pair[0]);
                    Long builds = stock == null ? null : stock / count;
                    if (builds != null && (fewest == null || builds < fewest)) {
                        fewest = builds;
                    }
                    lines.add(new BomLine(pair[0], part == null ? pair[0] : part.name,
                            part == null ? "" : part.category, count, count(stock), count(builds)));
                }
                return new BomTable(attributes.getOrDefault("item", base.partId), lines, count(fewest));
            }).toList();
            return bom.data("tables", tables).render();
        });
    }

    public record Machine(String partId, String item, String stock) {
    }

    public record Row(String partId, String name, String category, String stock, String conditions,
                      List<String> marks) {
    }

    /** 機材と部品の対応表と、在庫の残数。 */
    @GET
    @Path("admin/matrix")
    @Produces(MediaType.TEXT_HTML)
    public String matrixPage() {
        return QuarkusTransaction.requiringNew().call(() -> {
            List<Part> all = Part.list("order by category, partId");
            List<Part> bases = all.stream().filter(p -> "BASE".equals(p.category))
                    .sorted(Comparator.comparing((Part p) -> p.partId)).toList();
            List<Machine> machines = bases.stream().map(base -> {
                String item = strings(base).getOrDefault("item", base.partId);
                return new Machine(base.partId, item, count(stockBoard.machine(item)));
            }).toList();
            List<Row> rows = all.stream()
                    .filter(p -> p.active && !List.of("BASE", "FEE", "COLOR").contains(p.category))
                    .map(part -> {
                        List<String> requires = list(part.requires);
                        List<String> marks = bases.stream()
                                .map(base -> Compatibility.mark(strings(base), strings(part), requires).label)
                                .toList();
                        return new Row(part.partId, part.name, part.category,
                                count(stockBoard.part(part.partId)),
                                String.join(" / ", Compatibility.others(requires)), marks);
                    }).toList();
            return matrix.data("machines", machines).data("rows", rows).render();
        });
    }

    private static String count(Long quantity) {
        return quantity == null ? "―" : quantity.toString();
    }

    @SuppressWarnings("unchecked")
    private Map<String, String> strings(Part part) {
        return mapper.readValue(part.attributes, Map.class);
    }

    @SuppressWarnings("unchecked")
    private List<String> list(String json) {
        return mapper.readValue(json, List.class);
    }

    @SuppressWarnings("unchecked")
    @GET
    @Path("admin")
    @Produces(MediaType.TEXT_HTML)
    public String page() {
        return QuarkusTransaction.requiringNew().call(() -> {
            TemplateInstance page = admin
                    .data("approvals", Approval.list("decision is null order by createdAt"))
                    .data("equipment", Equipment.list("order by station"))
                    .data("parts", Part.<Part>list("order by partId").stream()
                            .map(p -> Map.of("part", p, "conditions",
                                    String.join("\n", (List<String>) mapper.readValue(p.requires, List.class)),
                                    "lead", String.valueOf(mapper.readValue(p.attributes, Map.class)
                                            .getOrDefault("leadSeconds", "0"))))
                            .toList());
            return page.render();
        });
    }

    @POST
    @Path("admin/approvals/{id}")
    @Consumes(MediaType.APPLICATION_FORM_URLENCODED)
    public Response decide(@PathParam("id") UUID id, @FormParam("decision") String decision,
                           @HeaderParam("Sec-Fetch-Site") String site) {
        sameOrigin(site);
        run(() -> engine.decide(id, decision, Instant.now()));
        return back();
    }

    @POST
    @Path("admin/parts/{partId}")
    @Consumes(MediaType.APPLICATION_FORM_URLENCODED)
    public Response editPart(@PathParam("partId") String partId, @FormParam("price") BigDecimal price,
                             @FormParam("extraSeconds") int extraSeconds, @FormParam("active") String active,
                             @FormParam("requires") String requires,
                             @FormParam("leadSeconds") Integer leadSeconds,
                             @HeaderParam("Sec-Fetch-Site") String site) {
        sameOrigin(site);
        Map<String, String> attributes = leadSeconds == null ? null : withLead(partId, leadSeconds);
        run(() -> engine.updatePart(partId, new PartChange(null, null, null, price, extraSeconds, active != null,
                attributes, requires == null ? null : requires.lines().map(String::trim).filter(l -> !l.isEmpty()).toList()),
                Instant.now()));
        return back();
    }

    /** 部品の属性に、取り寄せの秒を入れる (0 は取り寄せなし)。 */
    @SuppressWarnings("unchecked")
    private Map<String, String> withLead(String partId, int leadSeconds) {
        if (leadSeconds < 0 || leadSeconds > 590) {
            throw new BadRequestException("取り寄せの時間は 0 から 590 秒です");
        }
        Map<String, String> attributes = new java.util.LinkedHashMap<>(QuarkusTransaction.requiringNew().call(() -> {
            Part part = Part.findById(partId);
            return part == null ? Map.of() : (Map<String, String>) mapper.readValue(part.attributes, Map.class);
        }));
        if (leadSeconds == 0) {
            attributes.remove("leadSeconds");
        } else {
            attributes.put("leadSeconds", String.valueOf(leadSeconds));
        }
        return attributes;
    }

    @GET
    @Path("api/parts")
    @Produces(MediaType.APPLICATION_JSON)
    public List<Part> parts() {
        return QuarkusTransaction.requiringNew().call(() -> Part.list("order by partId"));
    }

    @PUT
    @Path("api/parts/{partId}")
    @Consumes(MediaType.APPLICATION_JSON)
    public void updatePart(@PathParam("partId") String partId, PartChange update,
                           @HeaderParam("Sec-Fetch-Site") String site) {
        sameOrigin(site);
        run(() -> engine.updatePart(partId, update, Instant.now()));
    }

    private void run(Runnable action) {
        try {
            action.run();
        } catch (IllegalArgumentException | IllegalStateException e) {
            throw new BadRequestException(e.getMessage());
        }
        relay.flush();
    }

    /** 他のサイトから送らせる操作 (CSRF) を拒否する。 */
    private static void sameOrigin(String site) {
        if (site != null && !site.equals("same-origin") && !site.equals("none")) {
            throw new ForbiddenException();
        }
    }

    private static Response back() {
        return Response.seeOther(URI.create("/admin")).build();
    }
}
