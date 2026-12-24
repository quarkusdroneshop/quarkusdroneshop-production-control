package io.quarkusdroneshop.production.domain;

import io.quarkus.hibernate.orm.panache.PanacheEntityBase;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.UUID;

/** 担当者の判断待ち。type: FAILURE, QUARANTINE, DELAY。 */
@Entity
@Table(name = "approvals")
public class Approval extends PanacheEntityBase {
    @Id
    public UUID id;
    public String type;
    @Column(name = "work_order_id")
    public String workOrderId;
    public String detail;
    @Column(name = "created_at")
    public Instant createdAt;
    public String decision;
}
