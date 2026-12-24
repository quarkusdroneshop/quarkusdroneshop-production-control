package io.quarkusdroneshop.production;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;

/** 部品の追加と更新。null の項目は変えない (price と extraSeconds と active は必須)。 */
public record PartChange(String name, String category, String series, BigDecimal price, int extraSeconds,
                         boolean active, Map<String, String> attributes, List<String> requires) {
}
