package io.quarkusdroneshop.production;

import org.junit.jupiter.api.Test;

import java.util.Collections;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

class BomTest {

    private static final String BOM = "MOTOR_STD:4,FC_BASIC:1";

    private static String category(String id) {
        return id.split("_")[0];
    }

    @Test
    void 標準部品は個数の分だけ並ぶ() {
        assertEquals(4, Collections.frequency(Bom.expand(BOM, List.of(), BomTest::category), "MOTOR_STD"));
    }

    @Test
    void 同じ区分のオプションは標準部品と置き換わる() {
        assertEquals(List.of("FC_BASIC", "MOTOR_HEAVY", "MOTOR_HEAVY", "MOTOR_HEAVY", "MOTOR_HEAVY", "LED_1"),
                Bom.expand(BOM, List.of("MOTOR_HEAVY", "LED_1"), BomTest::category));
    }

    @Test
    void 標準と同じオプションは二重に数えない() {
        assertEquals(5, Bom.expand(BOM, List.of("MOTOR_STD"), BomTest::category).size());
    }

    @Test
    void 構成がなければオプションだけ() {
        assertEquals(List.of("LED_1"), Bom.expand(null, List.of("LED_1"), BomTest::category));
    }
}
