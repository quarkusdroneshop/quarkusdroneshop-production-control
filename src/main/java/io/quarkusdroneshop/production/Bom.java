package io.quarkusdroneshop.production;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;

/** 機材の標準構成 (部品表)。"部品ID:個数" をカンマで並べる。設計は demo-edge の doc/apps/bom.md。 */
public final class Bom {

    private Bom() {
    }

    /**
     * 1 台の製造で使う部品を、個数の分だけ並べて返す。
     * 標準部品と同じ区分のオプションは、標準部品と置き換える (個数は標準のまま)。
     */
    public static List<String> expand(String bom, List<String> options, Function<String, String> category) {
        Map<String, Integer> counts = new LinkedHashMap<>();
        Map<String, String> standard = new LinkedHashMap<>();
        if (bom != null && !bom.isBlank()) {
            for (String entry : bom.split(",")) {
                String[] pair = entry.trim().split(":");
                counts.put(pair[0], Integer.parseInt(pair[1]));
                standard.put(category.apply(pair[0]), pair[0]);
            }
        }
        for (String option : options) {
            String replaced = standard.get(category.apply(option));
            if (replaced == null) {
                counts.merge(option, 1, Integer::sum);
            } else if (!replaced.equals(option)) {
                counts.merge(option, counts.remove(replaced), Integer::sum);
            }
        }
        List<String> parts = new ArrayList<>();
        counts.forEach((id, count) -> parts.addAll(Collections.nCopies(count, id)));
        return parts;
    }
}
