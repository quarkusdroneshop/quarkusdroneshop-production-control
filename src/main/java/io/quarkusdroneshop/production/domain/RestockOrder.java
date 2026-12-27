package io.quarkusdroneshop.production.domain;

import io.quarkus.hibernate.orm.panache.PanacheEntityBase;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;

/** 補充の依頼。kind: PART, ITEM。state: PENDING, APPROVED, REJECTED。 */
@Entity
@Table(name = "restock_orders")
public class RestockOrder extends PanacheEntityBase {
    @Id
    @Column(name = "request_id")
    public String requestId;
    public String kind;
    @Column(name = "item_id")
    public String itemId;
    public int quantity;
    public String note;
    @Column(name = "requested_at")
    public Instant requestedAt;
    public String state;
    @Column(name = "approved_quantity")
    public Integer approvedQuantity;
    @Column(name = "decided_at")
    public Instant decidedAt;
}
