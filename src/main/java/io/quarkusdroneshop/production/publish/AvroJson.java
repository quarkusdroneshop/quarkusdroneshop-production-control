package io.quarkusdroneshop.production.publish;

import tools.jackson.databind.JsonNode;
import org.apache.avro.Conversions;
import org.apache.avro.LogicalTypes;
import org.apache.avro.Schema;
import org.apache.avro.generic.GenericData;

import java.io.IOException;
import java.io.InputStream;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/** outbox の JSON を、登録スキーマ (resources/avro) の GenericRecord にする。 */
final class AvroJson {

    private static final Map<String, Schema> SCHEMAS = new ConcurrentHashMap<>();

    private AvroJson() {
    }

    static Schema schema(String topic) {
        return SCHEMAS.computeIfAbsent(topic, name -> {
            try (InputStream in = Thread.currentThread().getContextClassLoader()
                    .getResourceAsStream("avro/" + name + ".avsc")) {
                if (in == null) {
                    throw new IllegalStateException("スキーマがありません: " + name);
                }
                return new Schema.Parser().parse(in);
            } catch (IOException e) {
                throw new IllegalStateException(e);
            }
        });
    }

    static Object convert(Schema schema, JsonNode node) {
        switch (schema.getType()) {
            case RECORD:
                GenericData.Record record = new GenericData.Record(schema);
                for (Schema.Field field : schema.getFields()) {
                    JsonNode value = node.get(field.name());
                    record.put(field.name(), value == null && field.hasDefaultValue()
                            ? GenericData.get().getDefaultValue(field)
                            : convert(field.schema(), value));
                }
                return record;
            case ARRAY:
                List<Object> list = new ArrayList<>();
                node.forEach(element -> list.add(convert(schema.getElementType(), element)));
                return list;
            case UNION:
                // このアプリが使う union は ["null", 型] だけ
                return node == null || node.isNull() ? null : convert(schema.getTypes().get(1), node);
            case MAP:
                Map<String, Object> map = new java.util.LinkedHashMap<>();
                if (node != null) {
                    node.properties().forEach(e -> map.put(e.getKey(), convert(schema.getValueType(), e.getValue())));
                }
                return map;
            case BYTES:
                // decimal だけを使う。JSON では文字列で持つ
                LogicalTypes.Decimal decimal = (LogicalTypes.Decimal) schema.getLogicalType();
                return new Conversions.DecimalConversion().toBytes(
                        new BigDecimal(node.asString()).setScale(decimal.getScale()), schema, decimal);
            case STRING:
                return node.asString();
            case LONG:
                return node.asLong();
            case INT:
                return node.asInt();
            case BOOLEAN:
                return node.asBoolean();
            default:
                throw new IllegalStateException("対応していない型: " + schema.getType());
        }
    }
}
