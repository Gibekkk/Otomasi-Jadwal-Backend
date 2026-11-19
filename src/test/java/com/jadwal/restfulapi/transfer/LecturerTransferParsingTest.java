package com.jadwal.restfulapi.transfer;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.LocalTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import com.jadwal.restfulapi.model.Schedule;
import com.jadwal.restfulapi.model.enums.Day;
import com.jadwal.restfulapi.model.enums.Religion;

/** Ketersediaan DLB (rentang jam <-> slot), jenis kelamin dan agama di file import dosen. */
class LecturerTransferParsingTest {

    private final List<Schedule> slots = new ArrayList<>();
    private final Map<String, Integer> order = new HashMap<>();

    @BeforeEach
    void setUp() {
        LocalTime start = LocalTime.of(7, 30);
        for (int i = 0; i < 6; i++) {
            slots.add(new Schedule("s" + i, start.plusMinutes(50L * i), start.plusMinutes(50L * (i + 1)), null, null));
            order.put("s" + i, i);
        }
    }

    @Test
    @DisplayName("ranges expand to every slot inside them; several formats are accepted")
    void parseRanges() {
        assertThat(LecturerTransfer.parseRanges("07:30-09:10", slots, Day.MONDAY)).containsExactly("s0", "s1");
        assertThat(LecturerTransfer.parseRanges("7.30 - 8.20; 10:00 s/d 11:40", slots, Day.MONDAY))
                .containsExactly("s0", "s3", "s4");
        assertThat(LecturerTransfer.parseRanges("07:30–08:20; 07:30-08:20", slots, Day.MONDAY)).containsExactly("s0");
        assertThat(LecturerTransfer.parseRanges(null, slots, Day.MONDAY)).isEmpty();
    }

    @Test
    @DisplayName("ranges must line up with slot boundaries and be valid times")
    void parseRangesErrors() {
        assertThatThrownBy(() -> LecturerTransfer.parseRanges("07:31-09:10", slots, Day.TUESDAY))
                .hasMessage("Tuesday: No Time Slot Starts At 07:31");
        assertThatThrownBy(() -> LecturerTransfer.parseRanges("07:30-09:00", slots, Day.TUESDAY))
                .hasMessage("Tuesday: No Time Slot Ends At 09:00");
        assertThatThrownBy(() -> LecturerTransfer.parseRanges("09:10-07:30", slots, Day.TUESDAY))
                .hasMessageContaining("Ends Before It Starts");
        assertThatThrownBy(() -> LecturerTransfer.parseRanges("25:00-26:00", slots, Day.TUESDAY))
                .hasMessageContaining("Invalid Time");
        assertThatThrownBy(() -> LecturerTransfer.parseRanges("morning", slots, Day.TUESDAY))
                .hasMessageContaining("Is Not A Time Range");
    }

    @Test
    @DisplayName("formatRanges merges consecutive slots, and parseRanges reads its output back unchanged")
    void formatRoundTrip() {
        String formatted = LecturerTransfer.formatRanges(List.of("s4", "s0", "s1", "s3"), slots, order);
        assertThat(formatted).isEqualTo("07:30-09:10; 10:00-11:40");
        assertThat(LecturerTransfer.parseRanges(formatted, slots, Day.FRIDAY)).containsExactly("s0", "s1", "s3", "s4");
        assertThat(LecturerTransfer.formatRanges(List.of(), slots, order)).isEmpty();
    }

    @Test
    @DisplayName("gender and religion accept English and Indonesian words")
    void genderAndReligion() {
        assertThat(LecturerTransfer.parseGender("L")).isTrue();
        assertThat(LecturerTransfer.parseGender("Perempuan")).isFalse();
        assertThat(LecturerTransfer.parseGender(null)).isNull();
        assertThatThrownBy(() -> LecturerTransfer.parseGender("x")).hasMessageContaining("Male Or Female");

        assertThat(LecturerTransfer.parseReligion("buddhism")).isEqualTo(Religion.BUDDHISM);
        assertThat(LecturerTransfer.parseReligion("Katolik")).isEqualTo(Religion.CATHOLIC);
        assertThat(LecturerTransfer.parseReligion("Konghucu")).isEqualTo(Religion.CONFUCIANISM);
        assertThat(LecturerTransfer.parseReligion(null)).isNull();
        assertThatThrownBy(() -> LecturerTransfer.parseReligion("Jedi")).hasMessage("Invalid Religion: Jedi");
    }
}
