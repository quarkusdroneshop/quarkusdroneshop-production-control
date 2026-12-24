package io.quarkusdroneshop.production.domain;

import io.quarkus.hibernate.orm.panache.PanacheEntityBase;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;

/** 受け付けた生産指示。同じ orderId には、同じ応答を返す。 */
@Entity
@Table(name = "production_orders")
public class ProductionOrder extends PanacheEntityBase {
    @Id
    @Column(name = "order_id")
    public String orderId;
    @Column(name = "requested_at")
    public Instant requestedAt;
    @Column(name = "promised_due_at")
    public Instant promisedDueAt;
    @Column(name = "delivery_option")
    public String deliveryOption;
    public String result;
    public String reason;
    @Column(name = "rejected_lines")
    public String rejectedLines;
}
