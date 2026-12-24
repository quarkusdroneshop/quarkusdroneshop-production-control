package io.quarkusdroneshop.production;

import io.quarkusdroneshop.production.domain.Part;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 機材 (BASE) と部品の組み合わせを、部品カタログの条件から判定する。
 * 条件の書き方は web の Rules と同じ。注文の検査は web が行い、ここは一覧の表示に使う。
 */
public final class Compatibility {

    private static final Pattern BASE_EQUALS = Pattern.compile("BASE\\.(\\w+)=(.+)");
    private static final Pattern BASE_SUM = Pattern.compile("sum\\([\\w,]+\\)\\.(\\w+)<=BASE\\.(\\w+)");

    public enum Mark {
        OK("○"), CONDITIONAL("△"), NG("×");

        public final String label;

        Mark(String label) {
            this.label = label;
        }
    }

    private Compatibility() {
    }

    /** 機材に対する条件が満たされなければ NG。ほかの部品にも条件があれば CONDITIONAL。 */
    public static Mark mark(Map<String, String> base, Map<String, String> part, List<String> requires) {
        boolean conditional = false;
        for (String rule : requires) {
            Matcher equals = BASE_EQUALS.matcher(rule);
            Matcher sum = BASE_SUM.matcher(rule);
            if (equals.matches()) {
                String value = base.get(equals.group(1));
                if (value == null || !List.of(equals.group(2).split("\\|")).contains(value)) {
                    return Mark.NG;
                }
            } else if (sum.matches()) {
                // 部品1つで上限を超えるなら付かない。他の部品との合計は注文のときに決まる
                if (number(part, sum.group(1)) > number(base, sum.group(2))) {
                    return Mark.NG;
                }
            } else {
                conditional = true;
            }
        }
        return conditional ? Mark.CONDITIONAL : Mark.OK;
    }

    /** 機材の条件以外 (表の行に添える)。 */
    public static List<String> others(List<String> requires) {
        List<String> others = new ArrayList<>(requires);
        others.removeIf(rule -> BASE_EQUALS.matcher(rule).matches() || BASE_SUM.matcher(rule).matches());
        return others;
    }

    private static long number(Map<String, String> attributes, String name) {
        try {
            return Long.parseLong(attributes.getOrDefault(name, "0"));
        } catch (NumberFormatException e) {
            return 0;
        }
    }
}
