package io.quarkusdroneshop.production.domain;

import io.quarkus.hibernate.orm.panache.PanacheEntityBase;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

/** 計画の版。1 行だけ。 */
@Entity
@Table(name = "plans")
public class Plan extends PanacheEntityBase {
    @Id
    public int id;
    public long version;
}
