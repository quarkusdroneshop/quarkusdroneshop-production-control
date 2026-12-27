package io.quarkusdroneshop.production;

import io.quarkus.narayana.jta.QuarkusTransaction;
import io.quarkusdroneshop.production.domain.RestockOrder;
import io.quarkusdroneshop.production.publish.Publisher;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

/** 在庫の補充。バックオフィスの依頼を受けて承認し、inventory への補充の依頼を送る。 */
@ApplicationScoped
public class RestockService {

    static final int MAX_QUANTITY = 99_999;

    @Inject
    Publisher publisher;

    /** 依頼を承認待ちにする。同じ依頼が届き直したら、今の状態を返し直すだけにする。 */
    public synchronized void receive(Map<String, Object> request) {
        QuarkusTransaction.requiringNew().run(() -> {
            String requestId = (String) request.get("requestId");
            RestockOrder order = RestockOrder.findById(requestId);
            if (order == null) {
                order = new RestockOrder();
                order.requestId = requestId;
                order.kind = (String) request.get("kind");
                order.itemId = (String) request.get("itemId");
                order.quantity = (Integer) request.get("quantity");
                check(order.kind, order.itemId, order.quantity);
                String note = (String) request.get("note");
                order.note = note == null || note.length() <= 200 ? note : note.substring(0, 200);
                order.requestedAt = Instant.ofEpochMilli((Long) request.get("requestedAt"));
                order.state = "PENDING";
                order.persist();
            }
            respond(order);
        });
    }

    public synchronized void approve(String requestId, int quantity, Instant now) {
        QuarkusTransaction.requiringNew().run(() -> {
            RestockOrder order = pending(requestId);
            check(order.kind, order.itemId, quantity);
            order.state = "APPROVED";
            order.approvedQuantity = quantity;
            order.decidedAt = now;
            send(order.kind, order.itemId, quantity, null, "restock-order|" + requestId, now);
            respond(order);
        });
    }

    public synchronized void reject(String requestId, Instant now) {
        QuarkusTransaction.requiringNew().run(() -> {
            RestockOrder order = pending(requestId);
            order.state = "REJECTED";
            order.decidedAt = now;
            respond(order);
        });
    }

    /** 生産管理からの直接の補充。quantity は補充後の残数で、0 は在庫切れ。 */
    public synchronized void restock(String kind, String itemId, int quantity, Integer restockSeconds, Instant now) {
        check(kind, itemId, quantity);
        if (restockSeconds != null && (restockSeconds < 0 || restockSeconds > 590)) {
            throw new IllegalArgumentException("補充にかかる秒数は 0 から 590 秒です");
        }
        QuarkusTransaction.requiringNew().run(() ->
                send(kind, itemId, quantity, restockSeconds, "restock|" + UUID.randomUUID(), now));
    }

    private static RestockOrder pending(String requestId) {
        RestockOrder order = RestockOrder.findById(requestId);
        if (order == null || !"PENDING".equals(order.state)) {
            throw new IllegalStateException("承認待ちの依頼ではありません");
        }
        return order;
    }

    private static void check(String kind, String itemId, int quantity) {
        if (!("PART".equals(kind) || "ITEM".equals(kind)) || itemId == null
                || !itemId.matches("[A-Za-z0-9_]{1,64}") || quantity < 0 || quantity > MAX_QUANTITY) {
            throw new IllegalArgumentException("品目か数が正しくありません (数は 0 から " + MAX_QUANTITY + ")");
        }
    }

    private void send(String kind, String itemId, int quantity, Integer restockSeconds, String idSource,
                      Instant now) {
        boolean part = "PART".equals(kind);
        Map<String, Object> message = new LinkedHashMap<>();
        message.put(part ? "partId" : "item", itemId);
        message.put("quantity", quantity);
        if (part) {
            message.put("restockSeconds", restockSeconds);
        }
        message.put("requestedAt", now.toEpochMilli());
        publisher.avro(part ? "request-parts-restock" : "request-inventory-restock", itemId, idSource, message);
    }

    private void respond(RestockOrder order) {
        Map<String, Object> message = new LinkedHashMap<>();
        message.put("requestId", order.requestId);
        message.put("kind", order.kind);
        message.put("itemId", order.itemId);
        message.put("state", order.state);
        message.put("quantity", order.approvedQuantity == null ? order.quantity : order.approvedQuantity);
        message.put("note", order.note);
        message.put("requestedAt", order.requestedAt.toEpochMilli());
        message.put("decidedAt", order.decidedAt == null ? null : order.decidedAt.toEpochMilli());
        publisher.avro("response-restock-order", order.requestId,
                "restock-response|" + order.requestId + "|" + order.state, message);
    }
}
