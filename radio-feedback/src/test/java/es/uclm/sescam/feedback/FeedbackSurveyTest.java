package es.uclm.sescam.feedback;

import es.uclm.sescam.feedback.api.SurveyAnswersDto;
import es.uclm.sescam.feedback.api.SurveyDto;
import es.uclm.sescam.feedback.domain.FeedbackSurvey;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;

class FeedbackSurveyTest {

    private static final long REQUEST = 7L;
    private static final String PATIENT = "DEMO-PATIENT-001";
    private static final Instant ANSWERED_AT = Instant.parse("2026-12-14T09:00:00Z");

    @Test
    void keepsTheAnswersOfThePatient() {
        FeedbackSurvey survey = FeedbackSurvey.answer(REQUEST, PATIENT,
                new SurveyAnswersDto(4, 5, 3, Optional.of("The staff was very kind")), "The staff was very kind",
                ANSWERED_AT);

        assertThat(survey.getId()).isNull();
        assertThat(survey.getRequestId()).isEqualTo(REQUEST);
        assertThat(survey.getPatientId()).isEqualTo(PATIENT);
        assertThat(survey.getPunctuality()).isEqualTo(4);
        assertThat(survey.getTreatment()).isEqualTo(5);
        assertThat(survey.getInformation()).isEqualTo(3);
        assertThat(survey.getComment()).isEqualTo("The staff was very kind");
        assertThat(survey.getAnsweredAt()).isEqualTo(ANSWERED_AT);
    }

    @Test
    void mapsTheSurveyAsTheClientReceivesIt() {
        FeedbackSurvey survey = FeedbackSurvey.answer(REQUEST, PATIENT,
                new SurveyAnswersDto(4, 5, 3, Optional.of("The staff was very kind")), "The staff was very kind",
                ANSWERED_AT);

        assertThat(survey.toDto()).isEqualTo(new SurveyDto(REQUEST,
                new SurveyAnswersDto(4, 5, 3, Optional.of("The staff was very kind")), ANSWERED_AT));
    }

    @Test
    void sendsAnEmptyCommentWhenThePatientWroteNone() {
        FeedbackSurvey survey = FeedbackSurvey.answer(REQUEST, PATIENT,
                new SurveyAnswersDto(4, 5, 3, Optional.empty()), null, ANSWERED_AT);

        assertThat(survey.getComment()).isNull();
        assertThat(survey.toDto().answers().comment()).isEmpty();
    }
}
