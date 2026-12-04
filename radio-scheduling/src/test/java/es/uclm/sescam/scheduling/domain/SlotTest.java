package es.uclm.sescam.scheduling.domain;

import org.junit.jupiter.api.Test;

import java.time.LocalDateTime;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;

class SlotTest {

    private static final LocalDateTime START = LocalDateTime.of(2026, 12, 7, 9, 0);
    private static final LocalDateTime END = START.plusMinutes(10);

    @Test
    void onlyIntersectingSlotsInTheSameRoomOverlap() {
        Slot slot = new Slot("RX-1", START, END);

        assertThat(slot.overlaps(new Slot("RX-1", START.plusMinutes(5), END.plusMinutes(5)))).isTrue();
        assertThat(slot.overlaps(new Slot("RX-1", END, END.plusMinutes(10)))).isFalse();
        assertThat(slot.overlaps(new Slot("RX-1", START.minusMinutes(10), START))).isFalse();
        assertThat(slot.overlaps(new Slot("US-2", START, END))).isFalse();
    }

    @Test
    void slotRequiresARoomAndAnEndAfterTheStart() {
        assertThatIllegalArgumentException().isThrownBy(() -> new Slot(null, START, END));
        assertThatIllegalArgumentException().isThrownBy(() -> new Slot(" ", START, END));
        assertThatIllegalArgumentException().isThrownBy(() -> new Slot("RX-1", START, START));
        assertThatIllegalArgumentException().isThrownBy(() -> new Slot("RX-1", END, START));
    }
}
