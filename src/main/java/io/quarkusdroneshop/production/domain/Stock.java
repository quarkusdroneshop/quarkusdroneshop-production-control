package io.quarkusdroneshop.production.domain;

import io.quarkus.hibernate.orm.panache.PanacheEntityBase;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;

/** 工場が公開した棚の状態の写し。 */
@Entity
@Table(name = "stock")
public class Stock extends PanacheEntityBase {
    @Id
    public String slot;
    public String color;
    @Column(name = "updated_at")
    public Instant updatedAt;
}
