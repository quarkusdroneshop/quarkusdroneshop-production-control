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
import jakarta.ws.rs.NotFoundException;
import jakarta.ws.rs.POST;
import jakarta.ws.rs.PUT;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.PathParam;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.Response;
import tools.jackson.databind.ObjectMapper;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.math.BigDecimal;
import java.net.URI;
import java.time.Instant;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.UUID;
import java.util.stream.Collectors;
import java.util.zip.CRC32;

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

    public record Machine(String partId, String item, String stock, String builds, List<Standard> standard,
                          int standardTotal) {
    }

    /** 標準構成の 1 行。 */
    public record Standard(String category, String name, String partId, int count) {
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
                // 標準部品の残数で作れる台数。いちばん少ない部品で決まる
                Long builds = standard(base).entrySet().stream()
                        .filter(need -> stockBoard.part(need.getKey()) != null)
                        .map(need -> stockBoard.part(need.getKey()) / need.getValue())
                        .min(Long::compare).orElse(null);
                Map<String, Part> byId = all.stream().collect(Collectors.toMap(p -> p.partId, p -> p));
                List<Standard> parts = standard(base).entrySet().stream().map(need -> {
                    Part part = byId.get(need.getKey());
                    return new Standard(part == null ? "" : part.category, part == null ? need.getKey() : part.name,
                            need.getKey(), need.getValue());
                }).toList();
                return new Machine(base.partId, item, count(stockBoard.machine(item)), count(builds), parts,
                        parts.stream().mapToInt(Standard::count).sum());
            }).toList();
            List<Row> rows = all.stream()
                    .filter(p -> p.active && !List.of("BASE", "FEE", "COLOR").contains(p.category))
                    .map(part -> {
                        List<String> requires = list(part.requires);
                        // 標準構成の部品は、○△×の代わりに 1 台の個数を出す
                        List<String> marks = bases.stream()
                                .map(base -> standard(base).containsKey(part.partId)
                                        ? "標準 " + standard(base).get(part.partId)
                                        : Compatibility.mark(strings(base), strings(part), requires).label)
                                .toList();
                        return new Row(part.partId, part.name, part.category,
                                count(stockBoard.part(part.partId)),
                                String.join(" / ", Compatibility.others(requires)), marks);
                    }).toList();
            return matrix.data("css", CSS_VERSION).data("machines", machines).data("rows", rows).render();
        });
    }

    /** 機材の標準構成 (部品ID と 1 台の個数)。"部品ID:個数" をカンマで並べて持つ。 */
    private Map<String, Integer> standard(Part base) {
        Map<String, Integer> counts = new java.util.LinkedHashMap<>();
        for (String entry : strings(base).getOrDefault("bom", "").split(",")) {
            String[] pair = entry.trim().split(":");
            if (pair.length == 2) {
                counts.put(pair[0], Integer.parseInt(pair[1]));
            }
        }
        return counts;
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
            List<Map<String, Object>> rows = Part.<Part>list("order by partId").stream()
                    .map(p -> Map.of("part", p, "conditions",
                            String.join("\n", (List<String>) mapper.readValue(p.requires, List.class)),
                            "lead", strings(p).getOrDefault("leadSeconds", "0"),
                            "detail", detail(p)))
                    .toList();
            TemplateInstance page = admin
                    .data("css", CSS_VERSION)
                    .data("groups", groups(rows))
                    .data("approvals", Approval.list("decision is null order by createdAt"))
                    .data("equipment", Equipment.list("order by station"))
                    .data("parts", rows);
            return page.render();
        });
    }

    /** 区分の表示名と並び順。ドローン本体を先頭にする。表にない区分は、区分の名前のまま後ろに出す。 */
    private static final List<Map.Entry<String, String>> CATEGORIES = List.of(
            Map.entry("BASE", "ドローン本体"), Map.entry("FRAME", "フレーム"), Map.entry("MOTOR", "モーター"),
            Map.entry("PROP", "プロペラ"), Map.entry("GUARD", "プロペラガード"), Map.entry("BATTERY", "バッテリー"),
            Map.entry("ESC", "ESC"), Map.entry("FC", "フライトコントローラー"), Map.entry("CANOPY", "キャノピー"),
            Map.entry("CAMERA", "カメラ"), Map.entry("SENSOR", "センサー"), Map.entry("LED", "LED"),
            Map.entry("BUZZER", "ブザー"), Map.entry("STORAGE", "SD カード"), Map.entry("PAD", "ランディングパッド"),
            Map.entry("CONTROLLER", "送信機"), Map.entry("GOGGLES", "ゴーグル"), Map.entry("SPARE", "予備バッテリー"),
            Map.entry("CHARGER", "充電器"), Map.entry("CASE", "ケース"), Map.entry("CARE", "保証サービス"),
            Map.entry("COLOR", "外装色"), Map.entry("FEE", "料金"));

    /** スタイルシートの中身が変わると URL も変わるようにする (ブラウザーは CSS を 1 日持ち続ける)。 */
    private static final String CSS_VERSION = version("META-INF/resources/admin.css");

    private static String version(String resource) {
        try (InputStream in = Thread.currentThread().getContextClassLoader().getResourceAsStream(resource)) {
            CRC32 crc = new CRC32();
            crc.update(in.readAllBytes());
            return Long.toHexString(crc.getValue());
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    public record Group(String id, String label, List<Map<String, Object>> rows) {
    }

    private static List<Group> groups(List<Map<String, Object>> rows) {
        Map<String, List<Map<String, Object>>> byCategory = rows.stream().collect(
                Collectors.groupingBy(row -> ((Part) row.get("part")).category));
        List<Group> groups = new java.util.ArrayList<>();
        for (Map.Entry<String, String> category : CATEGORIES) {
            List<Map<String, Object>> found = byCategory.remove(category.getKey());
            if (found != null) {
                groups.add(new Group(category.getKey(), category.getValue(), found));
            }
        }
        new TreeMap<>(byCategory).forEach((category, found) -> groups.add(new Group(category, category, found)));
        return groups;
    }

    /** 部品の詳細。スペックは "項目: 値" を 1 行に 1 つ持つ。 */
    private Detail detail(Part part) {
        Map<String, String> attributes = strings(part);
        List<Spec> specs = attributes.getOrDefault("specs", "").lines().filter(line -> !line.isBlank()).map(line -> {
            String[] pair = line.split("[:：]", 2);
            return pair.length == 2 ? new Spec(pair[0].trim(), pair[1].trim()) : new Spec(line.trim(), "");
        }).toList();
        return new Detail(attributes.getOrDefault("description", ""), attributes.getOrDefault("specs", ""), specs,
                attributes.getOrDefault("size", ""), attributes.getOrDefault("payload", ""), image(part),
                List.copyOf(standard(part).entrySet()));
    }

    public record Spec(String name, String value) {
    }

    public record Detail(String description, String specText, List<Spec> specs, String size, String payload,
                         String image, List<Map.Entry<String, Integer>> standard) {
    }

    /** 商品画像。機体は機種の絵、部品は部品の絵 (なければ区分の絵)。絵がなければ空。 */
    private static String image(Part part) {
        List<String> names = "BASE".equals(part.category) ? List.of("base/" + part.partId)
                : List.of("part/" + part.partId, "part/" + part.category);
        return names.stream()
                .filter(name -> name.matches("[a-z]+/[A-Za-z0-9_]+"))
                .map(name -> "images/" + name + ".svg")
                .filter(path -> Thread.currentThread().getContextClassLoader()
                        .getResource("META-INF/resources/" + path) != null)
                .findFirst().map(path -> "/" + path).orElse("");
    }

    @POST
    @Path("admin/parts/{partId}/detail")
    @Consumes(MediaType.APPLICATION_FORM_URLENCODED)
    public Response editDetail(@PathParam("partId") String partId, @FormParam("description") String description,
                               @FormParam("specs") String specs, @HeaderParam("Sec-Fetch-Site") String site) {
        sameOrigin(site);
        String text = text(description);
        String specText = text(specs);
        if (text.length() > 500 || specText.length() > 1000) {
            throw new BadRequestException("商品説明は 500 文字まで、スペックは 1000 文字までです");
        }
        PartChange change = QuarkusTransaction.requiringNew().call(() -> {
            Part part = Part.findById(partId);
            if (part == null) {
                throw new NotFoundException();
            }
            Map<String, String> attributes = new java.util.LinkedHashMap<>(strings(part));
            put(attributes, "description", text);
            put(attributes, "specs", specText);
            return new PartChange(null, null, null, part.price, part.extraSeconds, part.active, attributes, null);
        });
        run(() -> engine.updatePart(partId, change, Instant.now()));
        return Response.seeOther(URI.create("/admin#part-" + partId)).build();
    }

    private static String text(String value) {
        return value == null ? "" : value.replace("\r\n", "\n").strip();
    }

    private static void put(Map<String, String> attributes, String name, String value) {
        if (value.isEmpty()) {
            attributes.remove(name);
        } else {
            attributes.put(name, value);
        }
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
                attributes,
                requires == null ? null : requires.lines().map(String::trim).filter(l -> !l.isEmpty()).toList()),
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
