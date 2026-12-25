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
@TestProfile(ShipWithoutLineTest.Profile.class)
public class ShipWithoutLineTest {

    public static class Profile implements QuarkusTestProfile {
        @Override
        public Map<String, String> getConfigOverrides() {
            Map<String, String> config = new HashMap<>();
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
    void anOrderWithoutFittingShipsAtOnceWithoutUsingTheShelf() {
        engine.order(command("o1", null, "QDC_A101", "QDC_A101", "QDC_A101"), now);
        relay.flush();
        // 棚の白は 2 個だが、すぐ発送は棚を使わないので 3 件とも受ける
        assertEquals("ACCEPTED", sent("response-production-order").get(0).get("result").toString());
        assertEquals(3, sent(RESULT).size());
        assertTrue(works().stream().allMatch(w -> "GOOD".equals(w.state) && !w.allocated));
        engine.tick(now.plusSeconds(1));
        relay.flush();
        assertTrue(sent(WORK_ORDER).isEmpty());
    }

    @Test
    void aLeadTimePartWaitsAndThenShips() {
        Map<String, Object> command = command("o2", null, "QDC_A101");
        command.put("lines", List.of(Map.of("lineItemId", "o2-0", "item", "QDC_A101", "extraSeconds", 0,
                "partIds", List.of("GOGGLES"))));
        engine.order(command, now);
        relay.flush();
        assertEquals("WAITING", works().get(0).state);
        assertTrue(sent(RESULT).isEmpty());

        engine.tick(now.plusSeconds(89));
        assertEquals("WAITING", works().get(0).state);
        engine.tick(now.plusSeconds(90));
        relay.flush();
        assertEquals("GOOD", works().get(0).state);
        assertEquals(1, sent(RESULT).size());
        assertEquals(1, sent("request-parts-consume").size());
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

    private void slot(String slot, String color) {
        engine.stock(Map.of("slot", slot, "color", color, "updatedAt", now.toEpochMilli()), now);
    }

    private static List<WorkOrder> works() {
        return QuarkusTransaction.requiringNew().call(() -> WorkOrder.list("order by seq"));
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
}
