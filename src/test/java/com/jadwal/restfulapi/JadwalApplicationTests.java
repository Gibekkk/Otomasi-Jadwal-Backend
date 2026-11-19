package com.jadwal.restfulapi;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.LocalTime;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;

import com.jadwal.restfulapi.model.FreeTable;
import com.jadwal.restfulapi.model.Schedule;
import com.jadwal.restfulapi.repository.FreeTableRepository;
import com.jadwal.restfulapi.service.ScheduleService;
import com.jadwal.restfulapi.transfer.EntityTransfer;

/**
 * Smoke test: aplikasi bisa start, dan data dasar yang dibutuhkan sejak awal
 * (slot jadwal, baris free_tables, handler import/export) tersedia.
 */
@SpringBootTest
class JadwalApplicationTests {

    @Autowired private ScheduleService scheduleService;
    @Autowired private FreeTableRepository freeTableRepository;
    @Autowired private List<EntityTransfer> transfers;

    @Test
    @DisplayName("startup seeds 11 consecutive 50-minute slots from 07:30 to 16:40")
    void scheduleSlotsAreSeeded() {
        List<Schedule> slots = scheduleService.findAllScheduleSortedByTimeStart();
        assertThat(slots).hasSize(11);
        assertThat(slots.get(0).getTimeStart()).isEqualTo(LocalTime.of(7, 30));
        assertThat(slots.get(slots.size() - 1).getTimeEnd()).isEqualTo(LocalTime.of(16, 40));
        for (int i = 1; i < slots.size(); i++)
            assertThat(slots.get(i).getTimeStart()).isEqualTo(slots.get(i - 1).getTimeEnd());
    }

    @Test
    @DisplayName("startup creates the single free_tables row, not generating")
    void freeTableIsSeeded() {
        assertThat(freeTableRepository.count()).isEqualTo(1);
        FreeTable freeTable = freeTableRepository.findFirstByOrderByIdAsc().orElseThrow();
        assertThat(freeTable.getIsGenerating()).isFalse();
    }

    @Test
    @DisplayName("import/export handlers exist for every data tab except users and categories")
    void transferHandlersAreRegistered() {
        Set<String> keys = transfers.stream().map(EntityTransfer::key).collect(Collectors.toSet());
        assertThat(keys).containsExactlyInAnyOrder("room", "lab", "specialization", "submajor", "course", "lecturer",
                "timeline");
    }
}
