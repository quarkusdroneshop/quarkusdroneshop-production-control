package io.quarkusdroneshop.production;

import io.quarkusdroneshop.production.plan.Planner;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Random;

import static org.junit.jupiter.api.Assertions.*;

public class PlannerTest {

    static final long[] DURATIONS = {5000, 4000, 8000, 3000};

    @Test
    void stationsNeverOverlapAndStepsKeepTheirOrder() {
        Instant now = Instant.parse("2026-12-24T00:00:00Z");
        Random random = new Random(1);
        for (int run = 0; run < 200; run++) {
            List<Planner.Job> jobs = new ArrayList<>();
            for (int i = 0; i < 1 + random.nextInt(9); i++) {
                jobs.add(new Planner.Job("j" + i, random.nextInt(30), 0, null));
            }
            List<Planner.Slot> slots = Planner.plan(jobs, DURATIONS, now).slots();
            assertEquals(jobs.size() * 4, slots.size());
            for (int step = 0; step < 4; step++) {
                int s = step;
                List<Planner.Slot> station = slots.stream().filter(x -> x.step() == s)
                        .sorted(Comparator.comparing(Planner.Slot::start)).toList();
                for (int i = 1; i < station.size(); i++) {
                    assertFalse(station.get(i).start().isBefore(station.get(i - 1).end()));
                }
            }
            for (Planner.Job job : jobs) {
                List<Planner.Slot> own = slots.stream().filter(x -> x.id().equals(job.id())).toList();
                for (int i = 1; i < own.size(); i++) {
                    assertFalse(own.get(i).start().isBefore(own.get(i - 1).end()));
                }
            }
        }
    }
}
