package io.quarkusdroneshop.production;

import io.smallrye.reactive.messaging.annotations.Blocking;
import jakarta.enterprise.context.ApplicationScoped;
import org.apache.avro.generic.GenericRecord;
import org.eclipse.microprofile.reactive.messaging.Incoming;

import java.util.Collection;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.stream.Collectors;

/**
 * バックオフィス (inventory) が公開する在庫数の写し。対応表の表示と、部品の引き当てに使う。
 * 起動のたびに先頭から読み直すので、保存しない。
 */
@ApplicationScoped
public class StockBoard {

    private final Map<String, Long> parts = new ConcurrentHashMap<>();
    private final Map<String, Long> machines = new ConcurrentHashMap<>();
    private final Map<String, Integer> restockSeconds = new ConcurrentHashMap<>();
    private final Map<String, Set<String>> applied = new ConcurrentHashMap<>();

    @Incoming("parts-stock")
    @Blocking
    public void part(GenericRecord record) {
        put(parts, record, "partId");
        if (record == null) {
            return;
        }
        String partId = record.get("partId").toString();
        if (record.hasField("restockSeconds")) {
            restockSeconds.put(partId, (Integer) record.get("restockSeconds"));
        }
        if (record.hasField("appliedWorkOrderIds")) {
            applied.put(partId, ((Collection<?>) record.get("appliedWorkOrderIds")).stream()
                    .map(Object::toString).collect(Collectors.toSet()));
        }
    }

    @Incoming("component-stock")
    @Blocking
    public void machine(GenericRecord record) {
        put(machines, record, "item");
    }

    private static void put(Map<String, Long> map, GenericRecord record, String key) {
        // 削除の印 (値なし) は読み飛ばす
        if (record != null) {
            map.put(record.get(key).toString(), ((Number) record.get("quantity")).longValue());
        }
    }

    /** まだ届いていなければ null。 */
    public Long part(String partId) {
        return parts.get(partId);
    }

    public int restockSeconds(String partId) {
        return restockSeconds.getOrDefault(partId, 120);
    }

    /** その指図の消費が、在庫数にもう反映されているか。 */
    public boolean applied(String partId, String workOrderId) {
        return applied.getOrDefault(partId, Set.of()).contains(workOrderId);
    }

    public Long machine(String item) {
        return machines.get(item);
    }
}
