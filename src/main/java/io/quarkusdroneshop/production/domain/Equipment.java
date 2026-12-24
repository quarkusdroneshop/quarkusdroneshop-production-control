package io.quarkusdroneshop.production.domain;

import io.quarkus.hibernate.orm.panache.PanacheEntityBase;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

/** 工場が公開した設備の状態の写し。 */
@Entity
@Table(name = "equipment")
public class Equipment extends PanacheEntityBase {
    @Id
    public String station;
    public String state;
    @Column(name = "error_code")
    public String errorCode;
}
