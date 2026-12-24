package io.quarkusdroneshop.production.publish;

import io.quarkus.hibernate.orm.panache.PanacheEntityBase;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.util.UUID;

/** 送信予定。Kafka に届かない間もここに残し、あとで積んだ順に送る。 */
@Entity
@Table(name = "outbox")
public class Outbox extends PanacheEntityBase {
    @Id
    public UUID id;
    public long seq;
    public String topic;
    @Column(name = "msg_key")
    public String msgKey;
    /** JSON または AVRO */
    public String format;
    public String payload;
    public boolean sent;
}
