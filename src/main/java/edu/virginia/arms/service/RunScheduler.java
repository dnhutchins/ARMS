package edu.virginia.arms.service;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import net.javacrumbs.shedlock.spring.annotation.SchedulerLock;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.Clock;

/** The timer behind {@link RunLifecycleService}. All the decisions are in that class. */
@Slf4j
@Component
@RequiredArgsConstructor
public class RunScheduler {

    private final RunLifecycleService lifecycle;

    @Value("${arms.scheduler.enabled:true}")
    private boolean enabled;

    @Scheduled(fixedDelayString = "${arms.scheduler.interval-ms:60000}",
               initialDelayString = "${arms.scheduler.initial-delay-ms:30000}")
    @SchedulerLock(name = "arms-run-scheduler", lockAtMostFor = "PT30M", lockAtLeastFor = "PT1S")
    public void tick() {
        if (!enabled) {
            return;
        }
        try {
            lifecycle.runOnce(Clock.systemUTC());
        } catch (RuntimeException e) {
            log.error("Scheduler pass failed; the next one will try again", e);
        }
    }
}
