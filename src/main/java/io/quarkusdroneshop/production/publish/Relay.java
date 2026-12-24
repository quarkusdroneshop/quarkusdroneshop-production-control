package io.quarkusdroneshop.production.publish;

import tools.jackson.databind.ObjectMapper;
import io.quarkus.narayana.jta.QuarkusTransaction;
import io.smallrye.reactive.messaging.MutinyEmitter;
import io.smallrye.reactive.messaging.kafka.api.OutgoingKafkaRecordMetadata;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import org.eclipse.microprofile.reactive.messaging.Channel;
import org.eclipse.microprofile.reactive.messaging.Message;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.time.Duration;
import java.util.List;

/**
 * outbox を積んだ順に送り、送った行は消す。1 件でも失敗したら止めて、次の呼び出しで同じ所から送り直す。
 * 送信後の記録の前に落ちると同じメッセージが 2 回出るので、受け側は eventId で重複を除く。
 * レプリカは 1 の前提。
 */
@ApplicationScoped
public class Relay {

    private static final Logger LOGGER = LoggerFactory.getLogger(Relay.class);

    @Inject
    ObjectMapper mapper;

    @Inject
    @Channel("out-json")
    MutinyEmitter<String> json;

    @Inject
    @Channel("out-avro")
    MutinyEmitter<Object> avro;


    public synchronized void flush() {
        List<Outbox> pending = QuarkusTransaction.requiringNew()
                .call(() -> Outbox.list("sent = false order by seq"));
        for (Outbox message : pending) {
            try {
                send(message);
            } catch (RuntimeException e) {
                LOGGER.error("送信に失敗しました。後で送り直します: topic={} key={}", message.topic, message.msgKey, e);
                return;
            }
            QuarkusTransaction.requiringNew()
                    .run(() -> Outbox.delete("id = ?1", message.id));
        }
    }

    private void send(Outbox message) {
        OutgoingKafkaRecordMetadata<String> metadata = OutgoingKafkaRecordMetadata.<String>builder()
                .withTopic(message.topic)
                .withKey(message.msgKey)
                .build();
        Duration timeout = Duration.ofSeconds(10);
        if ("AVRO".equals(message.format)) {
            Object record = AvroJson.convert(AvroJson.schema(message.topic), mapper.readTree(message.payload));
            avro.sendMessage(Message.of(record).addMetadata(metadata)).await().atMost(timeout);
        } else {
            json.sendMessage(Message.of(message.payload).addMetadata(metadata)).await().atMost(timeout);
        }
    }
}
