package io.quarkusdroneshop.production;

import org.junit.jupiter.api.AfterEach;
import io.quarkus.narayana.jta.QuarkusTransaction;
import io.quarkus.test.junit.QuarkusTest;
import io.quarkus.test.junit.QuarkusTestProfile;
import io.quarkus.test.junit.TestProfile;
import io.quarkus.test.security.TestSecurity;
import io.quarkusdroneshop.production.domain.*;
import io.quarkusdroneshop.production.publish.Outbox;
import io.quarkusdroneshop.production.publish.Relay;
import io.smallrye.reactive.messaging.kafka.api.OutgoingKafkaRecordMetadata;
import io.smallrye.reactive.messaging.memory.TestOutgoing;
import io.smallrye.reactive.messaging.memory.TestingConnector;
import jakarta.inject.Inject;
import org.apache.avro.Schema;
import org.apache.avro.generic.GenericData;
import org.apache.avro.generic.GenericRecord;
import org.eclipse.microprofile.reactive.messaging.spi.Connector;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.time.Instant;
import java.util.*;

import static io.restassured.RestAssured.given;
import static org.awaitility.Awaitility.await;
import static org.hamcrest.Matchers.containsString;
import static org.junit.jupiter.api.Assertions.*;

@QuarkusTest
@TestProfile(ProductionTest.Profile.class)
public class ProductionTest {

    public static class Profile implements QuarkusTestProfile {
        @Override
        public Map<String, String> getConfigOverrides() {
            Map<String, String> config = new HashMap<>();
            // ここの注文は追加時間が 0 なので、ラインを通す設定で確かめる (すぐ発送は ShipWithoutLineTest)
            config.put("production.ship-without-line", "false");
            config.putAll(TestingConnector.switchIncomingChannelsToTesting("production-order", "work-order-reply",
                    "process-progress", "equipment-status", "warehouse-stock",
                    "parts-stock", "component-stock"));
            config.putAll(TestingConnector.switchOutgoingChannelsToTesting("out-json", "out-avro"));
            return config;
        }
    }

    static final String PLAN = "dataproduct-production-plan";
    static final String RESULT = "dataproduct-production-result";
    static final String WORK_ORDER = "request-work-order";

    @Inject
    ProductionEngine engine;

    @Inject
    Relay relay;

    @Inject
    @Connector("smallrye-testing")
    TestingConnector connector;

    @Inject
    RestockService restocks;

    Instant now = Instant.parse("2026-12-24T00:00:00Z");

    @BeforeEach
    void clean() {
        QuarkusTransaction.requiringNew().run(() -> {
            Approval.deleteAll();
            WorkOrder.deleteAll();
            ProductionOrder.deleteAll();
            Stock.deleteAll();
            ProcessedEvent.deleteAll();
            Outbox.deleteAll();
        });
        // 白 2、赤 1
        slot("A1", "WHITE");
        slot("A2", "WHITE");
        slot("B1", "RED");
        sink().clear();
    }

    @Test
    void stockIsNotAllocatedTwiceAndTheSameOrderGetsTheSameReply() {
        order("o1", "QDC_A101", "QDC_A102", "QDC_A103");
        order("o1", "QDC_A101", "QDC_A102", "QDC_A103");
        relay.flush();

        List<GenericRecord> replies = sent("response-production-order");
        assertEquals(2, replies.size());
        assertEquals("REJECTED", replies.get(0).get("result").toString());
        assertEquals("OUT_OF_STOCK", replies.get(0).get("reason").toString());
        assertEquals(1, ((List<?>) replies.get(0).get("rejectedLineItemIds")).size());
        assertEquals(replies.get(0).get("eventId"), replies.get(1).get("eventId"));
        assertEquals(2, works().size());
        assertEquals(2, sent(PLAN).size());
    }

    @Test
    void equipmentStatusIsStoredAndUpdated() {
        engine.equipment(Map.of("equipmentId", "HBW", "state", "IDLE"));
        engine.equipment(Map.of("equipmentId", "HBW", "state", "BUSY"));
        assertEquals("BUSY", QuarkusTransaction.requiringNew()
                .call(() -> Equipment.<Equipment>findById("HBW").state));
    }

    @Test
    void estimatesCoverAllCombinations() {
        engine.estimates(now);
        relay.flush();

        List<GenericRecord> estimates = sent("dataproduct-delivery-estimate");
        assertEquals(54, estimates.size());
        assertEquals(5, estimates.stream().filter(e -> (Boolean) e.get("acceptable")).count());
    }

    @Test
    void expressOvertakesOnlyWithinTheMargin() {
        for (int i = 3; i <= 9; i++) {
            slot("C" + i, "WHITE");
        }
        order("o1", "QDC_A101", "QDC_A101", "QDC_A101");
        Map<String, Object> express = command("o2", null, "QDC_A101");
        express.put("deliveryOption", "EXPRESS");
        engine.order(express, now);
        // 余裕の範囲なので、待ちの 3 件の前に入る
        assertEquals("o2", works().get(0).orderId);
        for (WorkOrder work : works()) {
            assertFalse(work.plannedEndAt.isAfter(work.dueBy));
        }
        engine.estimates(now);
        relay.flush();
        GenericRecord one = sent("dataproduct-delivery-estimate").stream()
                .filter(e -> (Integer) e.get("whiteQty") == 1 && (Integer) e.get("redQty") == 0)
                .reduce((a, b) -> b).orElseThrow();
        assertEquals(true, one.get("expressAvailable"));
        assertTrue((Long) one.get("expressDueAt") < (Long) one.get("earliestDueAt"));
    }

    @Test
    void workOrderIsSentResentAndCompleted() {
        order("o1", "QDC_A101");
        engine.tick(now);
        engine.tick(now.plusSeconds(30));
        engine.tick(now.plusSeconds(61));
        relay.flush();
        assertEquals(2, sent(WORK_ORDER).size());

        run(works().get(0), "WHITE");
        assertEquals("GOOD", works().get(0).state);
        assertEquals(1, sent(RESULT).get(0).get("goodQty"));
        assertEquals("GOOD", sent(PLAN).get(sent(PLAN).size() - 1).get("status").toString());
    }

    @Test
    void wrongColorIsReworkedOnceThenCancelled() {
        slot("A3", "WHITE");
        order("o1", "QDC_A101");
        run(works().get(0), "BLUE");
        assertEquals(true, sent(RESULT).get(0).get("reworkPlanned"));
        assertEquals(2, works().get(1).attempt);

        run(works().get(1), "BLUE");
        assertEquals(false, sent(RESULT).get(1).get("reworkPlanned"));
        assertEquals(2, works().size());
    }

    @Test
    void failureAndRejectionWaitForTheOperator() {
        order("o1", "QDC_A101");
        engine.tick(now);
        progress(works().get(0), "RETRIEVE", "FAILED", null);
        assertEquals("FAILED", works().get(0).state);
        engine.decide(pending().id, "RETRY", now);
        assertEquals(2, works().get(1).attempt);

        engine.tick(now.plusSeconds(1));
        engine.workOrderReply(Map.of("eventId", "r1", "workOrderId", works().get(1).workOrderId,
                "result", "REJECTED", "reason", "RANGE"), now);
        assertEquals("QUARANTINE", pending().type);
        engine.decide(pending().id, "CANCEL", now);
        relay.flush();

        assertEquals("CANCELLED", works().get(1).state);
        assertEquals(false, sent(RESULT).get(sent(RESULT).size() - 1).get("reworkPlanned"));
    }

    @Test
    void waitingForAStationIsNotATimeout() {
        for (int i = 3; i <= 9; i++) {
            slot("C" + i, "WHITE");
        }
        order("o1", "QDC_A101", "QDC_A101", "QDC_A101", "QDC_A101", "QDC_A101", "QDC_A101", "QDC_A101",
                "QDC_A101", "QDC_A101");
        engine.tick(now.plusSeconds(60));
        WorkOrder last = works().get(8);
        engine.tick(now.plusSeconds(60));
        for (WorkOrder work : works()) {
            if (work.state.equals("RELEASED")) {
                progress(work, "RETRIEVE", "STARTED", null);
                // 予定どおりの完了時刻の直後は、まだ超過ではない
                engine.tick(work.plannedEndAt.plusSeconds(1));
            }
        }
        assertEquals(0, QuarkusTransaction.requiringNew().call(() -> Approval.count()));
        assertNotNull(last);
    }

    @Test
    void latePlanIsPublishedOnlyAfterApproval() {
        engine.order(command("o1", now.toEpochMilli() + 1000, "QDC_A101"), now);
        relay.flush();
        assertTrue(sent(PLAN).isEmpty());

        engine.decide(pending().id, "APPROVE", now);
        relay.flush();
        assertEquals(1, sent(PLAN).size());
    }

    @Test
    void partUpdateIsPublishedAndScreensNeedTheRole() {
        given().redirects().follow(false).get("/admin").then().statusCode(401);
        given().contentType("application/json").body("{\"price\":1,\"extraSeconds\":0,\"active\":true}")
                .put("/api/parts/QDC_A101").then().statusCode(401);
        assertTrue(sent("dataproduct-parts-catalog").isEmpty());
    }

    @Test
    @TestSecurity(user = "op", roles = "operator")
    void operatorCanUpdateParts() {
        order("o1", "QDC_A101");
        engine.tick(now);
        progress(works().get(0), "RETRIEVE", "FAILED", null);
        given().get("/admin").then().statusCode(200).body(containsString("FAILURE"));
        given().header("Sec-Fetch-Site", "cross-site").formParam("price", "1").formParam("extraSeconds", 0)
                .post("/admin/parts/QDC_A101").then().statusCode(403);
        given().contentType("application/json").body("{\"price\":140.5,\"extraSeconds\":10,\"active\":true}")
                .put("/api/parts/QDC_A101").then().statusCode(204);

        GenericRecord part = sent("dataproduct-parts-catalog").get(0);
        assertEquals(10, part.get("extraSeconds"));
    }

    @Test
    @TestSecurity(user = "op", roles = "operator")
    void operatorCanEditPartDetails() {
        given().get("/admin").then().statusCode(200)
                .header("Strict-Transport-Security", containsString("max-age="))
                .body(containsString("軸間距離"), containsString("室内の練習にも使える"));
        given().get("/admin").then().body(containsString("/images/base/QDC_A105_Pro02.svg"),
                containsString("/images/part/CAMERA_4K.svg"), containsString("/images/part/BUZZER.svg"));
        String page = given().get("/admin").then().body(containsString("/admin.css?v="),
                containsString("id=\"cat-BASE\"")).extract().body().asString();
        assertTrue(page.indexOf("id=\"cat-BASE\"") < page.indexOf("id=\"cat-FRAME\""));
        given().get("/admin/matrix").then().body(containsString("class=\"popup\" id=\"std-QDC_A101\""));
        given().get("/images/base/QDC_A105_Pro02.svg").then().statusCode(200);
        given().redirects().follow(false).contentType("application/x-www-form-urlencoded; charset=UTF-8")
                .formParam("description", "説明の更新").formParam("specs", "重さ: 1 g")
                .post("/admin/parts/BUZZER/detail").then().statusCode(303);
        given().get("/admin").then().statusCode(200).body(containsString("説明の更新"), containsString("<th>重さ</th>"));
        assertTrue(sent("dataproduct-parts-catalog").stream()
                .anyMatch(record -> record.get("attributes").toString().contains("説明の更新")));
        given().formParam("description", "x".repeat(501)).formParam("specs", "")
                .post("/admin/parts/BUZZER/detail").then().statusCode(400);
        given().formParam("description", "x").formParam("specs", "")
                .post("/admin/parts/NO_SUCH/detail").then().statusCode(404);
        given().header("Sec-Fetch-Site", "cross-site").formParam("description", "x").formParam("specs", "")
                .post("/admin/parts/BUZZER/detail").then().statusCode(403);
    }

    @Test
    @TestSecurity(user = "op", roles = "operator")
    void restockOrderIsApprovedOnlyOnceAndSentToInventory() {
        QuarkusTransaction.requiringNew().run(() -> RestockOrder.deleteAll());
        Map<String, Object> request = Map.of("requestId", "r1", "kind", "PART", "itemId", "CAMERA_4K",
                "quantity", 50, "requestedAt", now.toEpochMilli());
        restocks.receive(request);
        restocks.receive(request);
        relay.flush();
        assertEquals(1, (long) QuarkusTransaction.requiringNew().call(() -> RestockOrder.count()));
        assertEquals("PENDING", sent("response-restock-order").get(0).get("state").toString());
        assertTrue(sent("request-parts-restock").isEmpty());
        given().get("/admin/stock").then().statusCode(200).body(containsString("承認待ち 1 件"),
                containsString("4K ジンバルカメラ"));

        given().redirects().follow(false).formParam("decision", "APPROVE").formParam("quantity", 40)
                .post("/admin/restock-orders/r1").then().statusCode(303);
        given().formParam("decision", "APPROVE").formParam("quantity", 40)
                .post("/admin/restock-orders/r1").then().statusCode(400);
        List<GenericRecord> restock = sent("request-parts-restock");
        assertEquals(1, restock.size());
        assertEquals(40, restock.get(0).get("quantity"));
        assertEquals("APPROVED", sent("response-restock-order").getLast().get("state").toString());
    }

    @Test
    @TestSecurity(user = "op", roles = "operator")
    void operatorCanRestockAndEmptyDirectly() {
        QuarkusTransaction.requiringNew().run(() -> RestockOrder.deleteAll());
        given().redirects().follow(false).formParam("action", "empty")
                .post("/admin/stock/item/QDC_A101").then().statusCode(303);
        assertEquals(0, sent("request-inventory-restock").get(0).get("quantity"));
        given().formParam("action", "restock").post("/admin/stock/part/BUZZER").then().statusCode(400);
        given().header("Sec-Fetch-Site", "cross-site").formParam("action", "empty")
                .post("/admin/stock/part/BUZZER").then().statusCode(403);
        given().get("/admin/stock").then().statusCode(200).body(containsString("action=\"/admin/stock/item/"));
        given().get("/admin/matrix").then().statusCode(200).body(containsString("/admin/stock?kind=part&filter=all&sel=BUZZER"));
        given().get("/admin/stock?kind=item").then().statusCode(200).body(containsString("在庫切れにする"));
        given().get("/admin/stock?filter=short&q=zzz").then().statusCode(200).body(containsString("ありません"));
    }

    @Test
    void commandArrivesThroughTheChannel() throws IOException {
        Schema schema = new Schema.Parser().parse(
                Thread.currentThread().getContextClassLoader().getResourceAsStream("avro/request-production-order.avsc"));
        Schema lineSchema = schema.getField("lines").schema().getElementType();
        GenericData.Record line = new GenericData.Record(lineSchema);
        line.put("lineItemId", "l1");
        line.put("item", "QDC_A105_Pro01");
        line.put("extraSeconds", 0);
        GenericData.Record record = new GenericData.Record(schema);
        record.put("eventId", "e1");
        record.put("orderId", "o9");
        record.put("requestedAt", now.toEpochMilli());
        record.put("deliveryOption", "NORMAL");
        record.put("lines", List.of(line));

        connector.source("production-order").deliver(record);
        await().until(() -> !works().isEmpty());
        assertEquals("RED", works().get(0).color);
    }

    private void run(WorkOrder work, String detected) {
        engine.tick(now.plusSeconds(1));
        for (String process : List.of("RETRIEVE", "TRANSPORT", "PROCESS", "SORT")) {
            progress(work, process, "STARTED", null);
            progress(work, process, "COMPLETED", process.equals("SORT") ? detected : null);
        }
        relay.flush();
    }

    private void progress(WorkOrder work, String process, String phase, String color) {
        Map<String, Object> message = new HashMap<>();
        message.put("eventId", work.workOrderId + process + phase);
        message.put("workOrderId", work.workOrderId);
        message.put("process", process);
        message.put("phase", phase);
        message.put("occurredAt", now.toEpochMilli());
        message.put("detectedColor", color);
        engine.progress(message, now);
    }

    @Test
    void audienceOrdersBeyondTheShelvesGoToTheSimulatedLine() {
        // 棚の白がない状態では、通常の注文は拒否し、観客の注文は模擬の製造ラインで作る
        io.quarkus.narayana.jta.QuarkusTransaction.requiringNew()
                .run(() -> io.quarkusdroneshop.production.domain.Stock.deleteAll());
        engine.order(command("normal", null, "QDC_A101"), now);
        Map<String, Object> audience = command("audience", null, "QDC_A101");
        audience.put("audience", true);
        engine.order(audience, now);
        io.quarkus.narayana.jta.QuarkusTransaction.requiringNew().run(() -> {
            var works = io.quarkusdroneshop.production.domain.WorkOrder
                    .<io.quarkusdroneshop.production.domain.WorkOrder>listAll();
            org.junit.jupiter.api.Assertions.assertEquals(1, works.size());
            org.junit.jupiter.api.Assertions.assertEquals("audience", works.get(0).orderId);
            org.junit.jupiter.api.Assertions.assertTrue(works.get(0).simulated);
            org.junit.jupiter.api.Assertions.assertFalse(works.get(0).allocated);
        });
    }

    private Map<String, Object> command(String orderId, Long promised, String... items) {
        List<Map<String, Object>> lines = new ArrayList<>();
        for (String item : items) {
            lines.add(Map.of("lineItemId", orderId + "-" + lines.size(), "item", item, "extraSeconds", 0));
        }
        Map<String, Object> command = new HashMap<>();
        command.put("orderId", orderId);
        command.put("requestedAt", now.toEpochMilli());
        command.put("promisedDueAt", promised);
        command.put("deliveryOption", "NORMAL");
        command.put("lines", lines);
        return command;
    }

    private void order(String orderId, String... items) {
        engine.order(command(orderId, null, items), now);
    }

    private void slot(String slot, String color) {
        engine.stock(Map.of("slot", slot, "color", color, "updatedAt", now.toEpochMilli()), now);
    }

    private static List<WorkOrder> works() {
        return QuarkusTransaction.requiringNew().call(() -> WorkOrder.list("order by seq"));
    }

    private static Approval pending() {
        return QuarkusTransaction.requiringNew().call(() -> Approval.find("decision is null").firstResult());
    }

    @Inject
    StockBoard stockBoard;

    @Test
    @TestSecurity(user = "op", roles = "operator")
    void 対応表に標準構成の個数が出る() {
        given().get("/admin/matrix").then().statusCode(200)
                .body(containsString("MOTOR_HEAVY"), containsString(">標準 4</a></td>"), containsString("title=\"QDC_A105_Pro02 の標準構成を表示\">標準 4</a>"));
    }

    @Test
    @TestSecurity(user = "op", roles = "operator")
    void 機体の見出しから標準構成を開ける() {
        given().get("/admin/matrix").then().statusCode(200)
                .body(containsString("href=\"#std-QDC_A103\""), containsString("id=\"std-QDC_A103\""),
                        containsString("QDC_A103 の標準構成"), containsString("部品 13 個"), containsString("×4"));
    }

    @Test
    @TestSecurity(user = "op", roles = "operator")
    void matrixShowsCompatibilityAndStock() {
        Schema schema = new Schema.Parser().parse(
                "{\"type\":\"record\",\"name\":\"S\",\"fields\":[{\"name\":\"partId\",\"type\":\"string\"},"
                        + "{\"name\":\"quantity\",\"type\":\"int\"}]}");
        GenericData.Record record = new GenericData.Record(schema);
        record.put("partId", "CAMERA_4K");
        record.put("quantity", 42);
        stockBoard.part(record);

        given().get("/admin/matrix").then().statusCode(200)
                .body(containsString("CAMERA_4K"))
                .body(containsString(">42</a></td>"));
    }

    @Test
    void compatibilityFollowsBaseRules() {
        Map<String, String> base = Map.of("size", "S", "payload", "150", "item", "QDC_A101");
        assertEquals(Compatibility.Mark.OK, Compatibility.mark(base, Map.of(), List.of("BASE.size=S|M")));
        assertEquals(Compatibility.Mark.NG, Compatibility.mark(base, Map.of(), List.of("BASE.size=L")));
        assertEquals(Compatibility.Mark.NG, Compatibility.mark(base, Map.of("weight", "200"),
                List.of("sum(CAMERA,SENSOR).weight<=BASE.payload")));
        assertEquals(Compatibility.Mark.CONDITIONAL,
                Compatibility.mark(base, Map.of(), List.of("BASE.size=S", "MOTOR.power=low")));
    }

    @Test
    void outOfStockPartWaitsForRestockThenIsConsumed() {
        partStock("WAIT_PART", 0);
        Map<String, Object> command = command("o1", null, "QDC_A101");
        command.put("lines", List.of(Map.of("lineItemId", "o1-0", "item", "QDC_A101", "extraSeconds", 0,
                "partIds", List.of("WAIT_PART"))));
        engine.order(command, now);
        engine.tick(now.plusSeconds(1));
        relay.flush();
        assertEquals("WAITING", works().get(0).state);
        assertTrue(works().get(0).plannedStartAt.isAfter(now.plusSeconds(100)));
        assertEquals(0, sent(WORK_ORDER).size());

        partStock("WAIT_PART", 1);
        engine.tick(now.plusSeconds(2));
        engine.tick(now.plusSeconds(3));
        assertTrue(works().get(0).holdsParts);
        run(works().get(0), "WHITE");
        assertEquals("GOOD", works().get(0).state);
        assertEquals(1, sent("request-parts-consume").size());
    }

    private void partStock(String partId, int quantity) {
        Schema schema = new Schema.Parser().parse(
                "{\"type\":\"record\",\"name\":\"S\",\"fields\":[{\"name\":\"partId\",\"type\":\"string\"},"
                        + "{\"name\":\"quantity\",\"type\":\"int\"}]}");
        GenericData.Record record = new GenericData.Record(schema);
        record.put("partId", partId);
        record.put("quantity", quantity);
        stockBoard.part(record);
    }

    private TestOutgoing<Object> sink() {
        return connector.sink("out-avro");
    }

    private List<GenericRecord> sent(String topic) {
        return sink().sent().stream()
                .filter(m -> m.getMetadata(OutgoingKafkaRecordMetadata.class).orElseThrow().getTopic().equals(topic))
                .map(m -> (GenericRecord) m.getPayload())
                .toList();
    }

    // ---- データ契約の品質条件 (request.md「データ契約」)。どのテストで出たメッセージも、満たすこと ----

    @AfterEach
    void publishedDataMeetsTheContract() {
        relay.flush();
        for (GenericRecord r : sent("dataproduct-delivery-estimate")) {
            assertTrue((int) r.get("whiteQty") >= 0 && (int) r.get("redQty") >= 0, r.toString());
            assertTrue((long) r.get("expiresAt") > (long) r.get("calculatedAt"), r.toString());
            assertTrue(!(boolean) r.get("acceptable") || r.get("earliestDueAt") != null, r.toString());
        }
        for (GenericRecord r : sent(PLAN)) {
            assertPresent(r, "workOrderId");
            assertTrue((long) r.get("plannedEndAt") >= (long) r.get("plannedStartAt"), r.toString());
            assertTrue((int) r.get("attempt") >= 1, r.toString());
        }
        for (GenericRecord r : sent(RESULT)) {
            assertPresent(r, "workOrderId");
            assertTrue((int) r.get("goodQty") >= 0 && (int) r.get("defectQty") >= 0, r.toString());
        }
        for (GenericRecord r : sent("dataproduct-parts-catalog")) {
            assertPresent(r, "partId");
            // price は decimal (bytes)。符号は先頭のビット
            assertTrue(((java.nio.ByteBuffer) r.get("price")).duplicate().get() >= 0, r.toString());
            assertTrue((int) r.get("extraSeconds") >= 0, r.toString());
        }
    }

    @Test
    @TestSecurity(user = "op", roles = "operator")
    void everyDataProductIsPublishedForTheContractCheck() {
        order("o1", "QDC_A101");
        engine.estimates(now);
        run(works().get(0), "WHITE");
        given().contentType("application/json").body("{\"price\":140.5,\"extraSeconds\":10,\"active\":true}")
                .put("/api/parts/QDC_A101").then().statusCode(204);
        relay.flush();
        for (String topic : List.of("dataproduct-delivery-estimate", PLAN, RESULT, "dataproduct-parts-catalog")) {
            assertFalse(sent(topic).isEmpty(), topic);
        }
    }

    private static void assertPresent(GenericRecord record, String key) {
        assertTrue(record.get(key) != null && !record.get(key).toString().isBlank(), record.toString());
    }
}
