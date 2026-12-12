package es.uclm.sescam.jobs.application;

import es.uclm.sescam.request.api.IRequestService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * The Scheduler of CU-07 (step 5 of the main flow): once a day it asks {@code radio-request} to create the requests of
 * the follow-up series whose date has come (D-51).
 *
 * <p>The run is daily at {@code radio.jobs.follow-ups.cron} (default 00:05) in the time zone of the hospital. It also
 * runs once when the application is ready, so the dates that came while it was stopped are created at once instead of
 * the next night; {@code generateDueFollowUps()} is idempotent, so that extra run never duplicates a request.
 * {@code radio.jobs.enabled=false} switches both off. A failed run is logged and never stops the timer: the next run
 * creates what is missing (E5).
 */
@Component
public class FollowUpJob {

    private static final Logger LOG = LoggerFactory.getLogger(FollowUpJob.class);

    private final IRequestService requests;
    private final boolean enabled;

    /**
     * Creates the job.
     *
     * @param requests the request service that generates the due follow-up requests
     * @param enabled  {@code radio.jobs.enabled}: whether the run at start-up is done (the daily run is switched by
     *                 {@code JobsSchedulingConfig})
     */
    public FollowUpJob(IRequestService requests, @Value("${radio.jobs.enabled:true}") boolean enabled) {
        this.requests = requests;
        this.enabled = enabled;
    }

    /** The daily run of the timer. */
    @Scheduled(cron = "${radio.jobs.follow-ups.cron:0 5 0 * * *}", zone = "Europe/Madrid")
    public void run() {
        try {
            int created = requests.generateDueFollowUps();
            if (created > 0) {
                LOG.info("Follow-up job created {} request(s)", created);
            }
        } catch (RuntimeException failure) {
            LOG.error("Follow-up job failed; it runs again at the next scheduled time", failure);
        }
    }

    /** The run at start-up, unless the timers are switched off. */
    @EventListener(ApplicationReadyEvent.class)
    public void runWhenReady() {
        if (enabled) {
            run();
        }
    }
}
