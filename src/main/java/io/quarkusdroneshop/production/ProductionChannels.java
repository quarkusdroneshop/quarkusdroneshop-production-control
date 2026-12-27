package io.quarkusdroneshop.production;

import io.quarkus.scheduler.Scheduled;
import io.quarkusdroneshop.production.publish.Relay;
import io.smallrye.reactive.messaging.annotations.Blocking;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import org.apache.avro.Schema;
import org.apache.avro.generic.GenericRecord;
import org.eclipse.microprofile.reactive.messaging.Incoming;

import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** 受信と定期処理。 */
@ApplicationScoped
public class ProductionChannels {

    @Inject
    ProductionEngine engine;

    @Inject
    Relay relay;

    @Incoming("production-order")
    @Blocking
    public void order(GenericRecord record) {
        engine.order(map(record), Instant.now());
        relay.flush();
    }

    @Incoming("work-order-reply")
    @Blocking
    public void reply(GenericRecord record) {
        engine.workOrderReply(map(record), Instant.now());
        relay.flush();
    }

    @Incoming("process-progress")
    @Blocking
    public void progress(GenericRecord record) {
        engine.progress(map(record), Instant.now());
        relay.flush();
    }

    @Incoming("equipment-status")
    @Blocking
    public void equipment(GenericRecord record) {
        engine.equipment(map(record));
    }

    @Incoming("warehouse-stock")
    @Blocking
    public void stock(GenericRecord record) {
        engine.stock(map(record), Instant.now());
    }

    @Inject
    RestockService restocks;

    @Incoming("restock-order")
    @Blocking
    public void restockOrder(GenericRecord record) {
        restocks.receive(map(record));
        relay.flush();
    }

    @Scheduled(every = "1s", concurrentExecution = Scheduled.ConcurrentExecution.SKIP)
    void tick() {
        engine.tick(Instant.now());
        relay.flush();
    }

    @Scheduled(every = "30s", concurrentExecution = Scheduled.ConcurrentExecution.SKIP)
    void estimates() {
        engine.estimates(Instant.now());
        relay.flush();
    }

    /** Avro のレコードを、素の Map にする。 */
    static Map<String, Object> map(GenericRecord record) {
        Map<String, Object> map = new LinkedHashMap<>();
        for (Schema.Field field : record.getSchema().getFields()) {
            map.put(field.name(), plain(record.get(field.name())));
        }
        return map;
    }

    private static Object plain(Object value) {
        if (value instanceof GenericRecord record) {
            return map(record);
        }
        if (value instanceof List<?> list) {
            return list.stream().map(ProductionChannels::plain).toList();
        }
        // 文字列 (Utf8) と enum は String にする
        return value == null || value instanceof Number || value instanceof Boolean ? value : value.toString();
    }
}
