package io.quarkusdroneshop.production.plan;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

/**
 * 受付順の計画。入力だけで決まる関数で、段階 2、3 はここを差し替える。
 * 出庫、搬送、加工、仕分けの各ステーションは、同時に 1 件。
 */
public final class Planner {

    public static final int STEPS = 4;
    private static final int PROCESS = 2;

    /**
     * @param stepsDone 終わった工程の数
     * @param stepStartedAt 実行中の工程の開始時刻。実行中でなければ null
     */
    public record Job(String id, int extraSeconds, int stepsDone, Instant stepStartedAt) {
    }

    public record Slot(String id, int step, Instant start, Instant end) {
    }

    public record Planned(String id, Instant start, Instant end) {
    }

    public record Result(List<Planned> jobs, List<Slot> slots) {
    }

    private Planner() {
    }

    public static Result plan(List<Job> jobs, long[] durationsMs, Instant now) {
        Instant[] free = new Instant[STEPS];
        Arrays.fill(free, now);
        // 始まっている指図を先に置き、残りは受付順
        List<Job> ordered = new ArrayList<>(jobs);
        ordered.sort((a, b) -> Boolean.compare(!started(a), !started(b)));
        List<Planned> planned = new ArrayList<>();
        List<Slot> slots = new ArrayList<>();
        for (Job job : ordered) {
            Instant ready = now;
            Instant first = null;
            for (int step = job.stepsDone(); step < STEPS; step++) {
                long ms = durationsMs[step] + (step == PROCESS ? job.extraSeconds() * 1000L : 0);
                Instant start = ready.isAfter(free[step]) ? ready : free[step];
                Instant end = start.plusMillis(ms);
                if (step == job.stepsDone() && job.stepStartedAt() != null) {
                    start = job.stepStartedAt();
                    Instant expected = start.plusMillis(ms);
                    end = expected.isAfter(now) ? expected : now;
                }
                slots.add(new Slot(job.id(), step, start, end));
                free[step] = end;
                ready = end;
                first = first == null ? start : first;
            }
            planned.add(new Planned(job.id(), first == null ? now : first, ready));
        }
        return new Result(planned, slots);
    }

    /**
     * 特急の指図 group を、待ちの指図 waiting のできるだけ前に入れる。
     * どの指図の完了予定も、限度 limit (過ぎているものは今の予定) より遅くしない位置を選ぶ。
     * 前の特急は追い越さない。入れられる位置がなければ末尾。
     *
     * @param fixed 指示済みか実行中の指図。順番は変えない
     * @param expressCount waiting の先頭から続く特急の数
     * @return waiting に group を入れた順番
     */
    public static List<Job> insertExpress(List<Job> fixed, List<Job> waiting, int expressCount, List<Job> group,
                                          Map<String, Instant> limit, long[] durationsMs, Instant now) {
        Map<String, Instant> current = ends(concat(fixed, waiting), durationsMs, now);
        for (int at = expressCount; at < waiting.size(); at++) {
            List<Job> order = new ArrayList<>(waiting);
            order.addAll(at, group);
            Map<String, Instant> ends = ends(concat(fixed, order), durationsMs, now);
            boolean ok = current.entrySet().stream().allMatch(e -> {
                Instant due = limit.get(e.getKey());
                Instant max = due == null || due.isBefore(e.getValue()) ? e.getValue() : due;
                return !ends.get(e.getKey()).isAfter(max);
            });
            if (ok) {
                return order;
            }
        }
        return concat(waiting, group);
    }

    private static List<Job> concat(List<Job> a, List<Job> b) {
        List<Job> all = new ArrayList<>(a);
        all.addAll(b);
        return all;
    }

    private static Map<String, Instant> ends(List<Job> jobs, long[] durationsMs, Instant now) {
        return plan(jobs, durationsMs, now).jobs().stream().collect(Collectors.toMap(Planned::id, Planned::end));
    }

    private static boolean started(Job job) {
        return job.stepsDone() > 0 || job.stepStartedAt() != null;
    }
}
