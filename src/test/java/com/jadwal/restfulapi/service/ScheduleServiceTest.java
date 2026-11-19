package com.jadwal.restfulapi.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.when;

import java.time.LocalTime;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import com.jadwal.restfulapi.model.Schedule;
import com.jadwal.restfulapi.repository.ScheduleRepository;

/** Perhitungan slot: urutan, jam selesai, dan aturan lab = sks + 2 slot. */
@ExtendWith(MockitoExtension.class)
class ScheduleServiceTest {

    @Mock private ScheduleRepository scheduleRepository;
    @InjectMocks private ScheduleService scheduleService;

    private List<Schedule> sorted;
    private Map<String, Integer> order;

    /** 5 slot 50 menit mulai 07:30, disimpan acak supaya pengurutan ikut diuji. */
    @BeforeEach
    void setUp() {
        List<Schedule> slots = new ArrayList<>();
        LocalTime start = LocalTime.of(7, 30);
        for (int i = 0; i < 5; i++) {
            slots.add(new Schedule("s" + i, start.plusMinutes(50L * i), start.plusMinutes(50L * (i + 1)), null, null));
        }
        List<Schedule> shuffled = new ArrayList<>(slots);
        Collections.reverse(shuffled);
        when(scheduleRepository.findAll()).thenReturn(shuffled);
        sorted = scheduleService.findAllScheduleSortedByTimeStart();
        order = scheduleService.buildScheduleOrderIndex(sorted);
    }

    @Test
    @DisplayName("slots are sorted by start time and indexed by id")
    void sortingAndIndex() {
        assertThat(sorted).extracting(Schedule::getId).containsExactly("s0", "s1", "s2", "s3", "s4");
        assertThat(order).containsEntry("s0", 0).containsEntry("s4", 4);
    }

    @Test
    @DisplayName("a lab occupies sks + 2 slots, theory exactly sks slots")
    void occupiedSlotCount() {
        assertThat(ScheduleService.occupiedSlotCount(1, true)).isEqualTo(3);
        assertThat(ScheduleService.occupiedSlotCount(2, false)).isEqualTo(2);
        assertThat(ScheduleService.occupiedSlotCount(2, null)).isEqualTo(2);
    }

    @Test
    @DisplayName("resolveTimeEnd returns the end of the last occupied slot")
    void resolveTimeEnd() {
        assertThat(scheduleService.resolveTimeEnd(sorted, order, sorted.get(0), 1, false)).isEqualTo(LocalTime.of(8, 20));
        assertThat(scheduleService.resolveTimeEnd(sorted, order, sorted.get(1), 3, false)).isEqualTo(sorted.get(3).getTimeEnd());
        assertThat(scheduleService.resolveTimeEnd(sorted, order, sorted.get(2), 1, true)).isEqualTo(sorted.get(4).getTimeEnd());
    }

    @Test
    @DisplayName("resolveTimeEnd rejects sessions that run past the last slot or start on an unknown slot (used by edits)")
    void resolveTimeEndIsStrict() {
        assertThatThrownBy(() -> scheduleService.resolveTimeEnd(sorted, order, sorted.get(3), 1, true))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("Exceeds");
        Schedule unknown = new Schedule("x", LocalTime.NOON, LocalTime.NOON, null, null);
        assertThatThrownBy(() -> scheduleService.resolveTimeEnd(sorted, order, unknown, 1, false))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("Not Found");
    }

    @Test
    @DisplayName("resolveDisplayTimeEnd never throws: it clamps to the last slot and returns null for unknown slots")
    void resolveDisplayTimeEndIsLenient() {
        assertThat(scheduleService.resolveDisplayTimeEnd(sorted, order, sorted.get(3), 1, true))
                .isEqualTo(sorted.get(4).getTimeEnd());
        assertThat(scheduleService.resolveDisplayTimeEnd(sorted, order, sorted.get(0), 2, false))
                .isEqualTo(sorted.get(1).getTimeEnd());
        assertThat(scheduleService.resolveDisplayTimeEnd(sorted, order, sorted.get(0), 0, false))
                .isEqualTo(sorted.get(0).getTimeEnd());
        assertThat(scheduleService.resolveDisplayTimeEnd(sorted, order,
                new Schedule("x", LocalTime.NOON, LocalTime.NOON, null, null), 1, false)).isNull();
        assertThat(scheduleService.resolveDisplayTimeEnd(sorted, order, null, 1, false)).isNull();
        assertThat(scheduleService.resolveDisplayTimeEnd(List.of(), Map.of(), sorted.get(0), 1, false)).isNull();
    }

    @Test
    @DisplayName("checkNonExistentSchedules returns only the ids that do not exist")
    void checkNonExistentSchedules() {
        when(scheduleRepository.findAllByIdIn(List.of("s0", "nope"))).thenReturn(List.of(sorted.get(0)));
        assertThat(scheduleService.checkNonExistentSchedules(List.of("s0", "nope"))).containsExactly("nope");
    }
}
