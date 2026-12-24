package io.quarkusdroneshop.production;

import io.smallrye.reactive.messaging.annotations.Blocking;
import jakarta.enterprise.context.ApplicationScoped;
import org.apache.avro.generic.GenericRecord;
import org.eclipse.microprofile.reactive.messaging.Incoming;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * バックオフィス (inventory) が公開する在庫数の写し。対応表の表示にだけ使う。
 * 起動のたびに先頭から読み直すので、保存しない。
 */
@ApplicationScoped
public class StockBoard {

    private final Map<String, Long> parts = new ConcurrentHashMap<>();
    private final Map<String, Long> machines = new ConcurrentHashMap<>();

    @Incoming("parts-stock")
    @Blocking
    public void part(GenericRecord record) {
        put(parts, record, "partId");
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

    public Long machine(String item) {
        return machines.get(item);
    }
}
