package io.quarkusdroneshop.production.publish;

import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import tools.jackson.databind.ObjectMapper;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicLong;

/** 共通形式のメッセージを outbox に積む。呼び出し側のトランザクションの中で使う。 */
@ApplicationScoped
public class Publisher {

    private static final AtomicLong SEQUENCE = new AtomicLong(System.currentTimeMillis() * 1000);

    @Inject
    ObjectMapper mapper;

    /** eventId は idSource の SHA-256。同じ出来事は、送り直しても同じ ID になる。 */
    public void avro(String topic, String key, String idSource, Map<String, Object> fields) {
        Map<String, Object> message = new LinkedHashMap<>();
        message.put("eventId", sha256(idSource));
        message.putAll(fields);
        add(topic, key, "AVRO", mapper.writeValueAsString(message));
    }

    public void json(String topic, String key, Object value) {
        add(topic, key, "JSON", mapper.writeValueAsString(value));
    }

    private static void add(String topic, String key, String format, String payload) {
        Outbox outbox = new Outbox();
        outbox.id = UUID.randomUUID();
        outbox.seq = SEQUENCE.incrementAndGet();
        outbox.topic = topic;
        outbox.msgKey = key;
        outbox.format = format;
        outbox.payload = payload;
        outbox.persist();
    }

    static String sha256(String value) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                    .digest(value.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}
