package es.uclm.sescam.jobs.application;

import es.uclm.sescam.jobs.infrastructure.JobsSchedulingConfig;
import es.uclm.sescam.request.api.IRequestService;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.scheduling.config.CronTask;
import org.springframework.scheduling.config.ScheduledTask;
import org.springframework.scheduling.config.ScheduledTaskHolder;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** The Scheduler of CU-07 (test cases J4–J7 of #195). */
class FollowUpJobTest {

    private final IRequestService requests = mock(IRequestService.class);
    private final FollowUpJob job = new FollowUpJob(requests, true);

    private final ApplicationContextRunner runner = new ApplicationContextRunner()
            .withUserConfiguration(JobsSchedulingConfig.class)
            .withBean(IRequestService.class, () -> requests)
            .withBean(FollowUpJob.class);

    @Test
    @DisplayName("J4 · each run calls generateDueFollowUps once")
    void eachRunGeneratesTheDueRequests() {
        when(requests.generateDueFollowUps()).thenReturn(3).thenReturn(0);

        job.run();
        job.run();

        verify(requests, times(2)).generateDueFollowUps();
    }

    @Test
    @DisplayName("J5 · a failed run does not propagate, so the timer keeps running")
    void aFailedRunDoesNotPropagate() {
        when(requests.generateDueFollowUps()).thenThrow(new IllegalStateException("database down"));

        assertThatCode(job::run).doesNotThrowAnyException();
    }

    @Test
    @DisplayName("J6 · by default it runs every day at 00:05 in the time zone of the hospital")
    void runsDailyInTheHospitalTimeZone() throws NoSuchMethodException {
        Scheduled scheduled = FollowUpJob.class.getMethod("run").getAnnotation(Scheduled.class);

        assertThat(scheduled.zone()).isEqualTo("Europe/Madrid");
        runner.run(context -> assertThat(cronExpressions(context.getBean(ScheduledTaskHolder.class)))
                .containsExactly("0 5 0 * * *"));
    }

    @Test
    @DisplayName("J6 · radio.jobs.follow-ups.cron changes the time of the run")
    void thePropertyChangesTheTime() {
        runner.withPropertyValues("radio.jobs.follow-ups.cron=0 30 6 * * *")
                .run(context -> assertThat(cronExpressions(context.getBean(ScheduledTaskHolder.class)))
                        .containsExactly("0 30 6 * * *"));
    }

    @Test
    @DisplayName("J7 · when the application is ready it generates the due requests once")
    void runsWhenTheApplicationIsReady() {
        job.runWhenReady();

        verify(requests).generateDueFollowUps();
    }

    @Test
    @DisplayName("J7 · with radio.jobs.enabled=false the run at start-up is not done")
    void noRunAtStartUpWhenTheTimersAreOff() {
        new FollowUpJob(requests, false).runWhenReady();

        verify(requests, never()).generateDueFollowUps();
    }

    private static List<String> cronExpressions(ScheduledTaskHolder holder) {
        return holder.getScheduledTasks().stream()
                .map(ScheduledTask::getTask)
                .filter(CronTask.class::isInstance)
                .map(task -> ((CronTask) task).getExpression())
                .toList();
    }
}
