package es.uclm.sescam.jobs.application;

import es.uclm.sescam.notification.api.INotificationService;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** The Scheduler of CU-02 (test cases J1–J2 of #142). */
class ReminderJobTest {

    private final INotificationService notifications = mock(INotificationService.class);
    private final ReminderJob job = new ReminderJob(notifications);

    @Test
    @DisplayName("J1 · each run calls sendDueReminders once")
    void eachRunSendsTheDueReminders() {
        when(notifications.sendDueReminders()).thenReturn(2).thenReturn(0);

        job.run();
        job.run();

        verify(notifications, times(2)).sendDueReminders();
    }

    @Test
    @DisplayName("J2 · a failed run does not propagate, so the timer keeps running")
    void aFailedRunDoesNotPropagate() {
        when(notifications.sendDueReminders()).thenThrow(new IllegalStateException("database down"));

        assertThatCode(job::run).doesNotThrowAnyException();
    }
}
