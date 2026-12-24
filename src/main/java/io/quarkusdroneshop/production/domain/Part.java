package io.quarkusdroneshop.production.domain;

import io.quarkus.hibernate.orm.panache.PanacheEntityBase;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.math.BigDecimal;

/** 部品カタログ。 */
@Entity
@Table(name = "parts")
public class Part extends PanacheEntityBase {
    @Id
    @Column(name = "part_id")
    public String partId;
    public String name;
    public String category;
    public String series;
    public BigDecimal price;
    @Column(name = "extra_seconds")
    public int extraSeconds;
    public boolean active;
    public long version;
    /** JSON のオブジェクト (値は文字列) */
    public String attributes = "{}";
    /** JSON の配列。組み合わせの条件 */
    public String requires = "[]";
}
