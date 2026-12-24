package io.quarkusdroneshop.production.plan;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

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

    private static boolean started(Job job) {
        return job.stepsDone() > 0 || job.stepStartedAt() != null;
    }
}
