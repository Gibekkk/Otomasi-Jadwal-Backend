package com.jadwal.restfulapi.service;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.Optional;

import org.springframework.stereotype.Service;

import com.jadwal.restfulapi.dto.BlockedTimeDTO;
import com.jadwal.restfulapi.model.BlockedTime;
import com.jadwal.restfulapi.model.Schedule;
import com.jadwal.restfulapi.model.User;
import com.jadwal.restfulapi.model.enums.Day;
import com.jadwal.restfulapi.repository.BlockedTimeRepository;

import lombok.RequiredArgsConstructor;

/** CRUD jam blokir (lihat BlockedTime). Hapus = soft delete. */
@Service
@RequiredArgsConstructor
public class BlockedTimeService {

    private final BlockedTimeRepository blockedTimeRepository;
    private final ScheduleService scheduleService;

    public record SlotRange(Schedule start, Schedule end) {
    }

    public Optional<BlockedTime> findById(String id) {
        if (id == null || id.isBlank())
            return Optional.empty();
        return blockedTimeRepository.findByIdAndDeletedAtIsNull(id);
    }

    /** Urut jam mulai, lalu nama. */
    public List<BlockedTime> findAll() {
        return blockedTimeRepository.findAllByDeletedAtIsNull().stream()
                .sorted(Comparator.comparing((BlockedTime b) -> b.getStartScheduleId().getTimeStart())
                        .thenComparing(BlockedTime::getName, String.CASE_INSENSITIVE_ORDER))
                .toList();
    }

    public boolean nameExists(String name) {
        return blockedTimeRepository.existsByNameIgnoreCaseAndDeletedAtIsNull(name);
    }

    public boolean nameExistsOther(String name, String id) {
        return blockedTimeRepository.existsByNameIgnoreCaseAndDeletedAtIsNullAndIdIsNot(name, id);
    }

    /**
     * @throws NoSuchElementException   slot tidak ada (404)
     * @throws IllegalArgumentException jam selesai sebelum jam mulai (400)
     */
    public SlotRange resolveRange(BlockedTimeDTO dto) {
        Schedule start = scheduleService.findScheduleById(dto.getStartScheduleId())
                .orElseThrow(() -> new NoSuchElementException("Start Schedule Not Found"));
        Schedule end = scheduleService.findScheduleById(dto.getEndScheduleId())
                .orElseThrow(() -> new NoSuchElementException("End Schedule Not Found"));
        if (end.getTimeStart().isBefore(start.getTimeStart()))
            throw new IllegalArgumentException("End Time Cannot Be Before Start Time");
        return new SlotRange(start, end);
    }

    public BlockedTime create(BlockedTimeDTO dto, SlotRange range, User user) {
        BlockedTime blockedTime = new BlockedTime();
        blockedTime.setCreatedBy(user);
        blockedTime.setCreatedAt(LocalDateTime.now());
        return save(blockedTime, dto, range, user);
    }

    public BlockedTime edit(BlockedTime blockedTime, BlockedTimeDTO dto, SlotRange range, User user) {
        return save(blockedTime, dto, range, user);
    }

    public void delete(BlockedTime blockedTime) {
        blockedTime.setDeletedAt(LocalDateTime.now());
        blockedTimeRepository.save(blockedTime);
    }

    private BlockedTime save(BlockedTime blockedTime, BlockedTimeDTO dto, SlotRange range, User user) {
        blockedTime.setName(dto.getName());
        blockedTime.getDays().clear();
        blockedTime.getDays().addAll(dto.toDays());
        blockedTime.setStartScheduleId(range.start());
        blockedTime.setEndScheduleId(range.end());
        blockedTime.setEditedBy(user);
        blockedTime.setUpdatedAt(LocalDateTime.now());
        return blockedTimeRepository.save(blockedTime);
    }

    public Map<String, Object> toResponse(BlockedTime blockedTime) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("id", blockedTime.getId());
        body.put("name", blockedTime.getName());
        List<String> days = new ArrayList<>();
        for (Day day : Day.values())
            if (blockedTime.getDays().contains(day))
                days.add(day.toString());
        body.put("days", days);
        body.put("startScheduleId", blockedTime.getStartScheduleId().getId());
        body.put("endScheduleId", blockedTime.getEndScheduleId().getId());
        body.put("timeStart", blockedTime.getStartScheduleId().getTimeStart());
        body.put("timeEnd", blockedTime.getEndScheduleId().getTimeEnd());
        body.put("createdAt", blockedTime.getCreatedAt());
        body.put("updatedAt", blockedTime.getUpdatedAt());
        return body;
    }
}
