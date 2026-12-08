package com.jadwal.restfulapi.dto;

import lombok.Setter;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;

import com.jadwal.restfulapi.model.enums.Day;

import lombok.AllArgsConstructor;
import lombok.Getter;
import lombok.NoArgsConstructor;

@Setter
@Getter
@NoArgsConstructor
@AllArgsConstructor
public class LectureDTO {
    private String day;
    private String scheduleId;
    private String lecturerId;
    private String roomId;
    private List<LectureSplitDTO> lectureSplitDatas;
    private List<LectureMergeDTO> lectureMergeIds;
    /**
     * Dosen pendamping (opsional). null = pendamping lama dipertahankan
     * (klien lama yang hanya mengirim lecturerId tetap berfungsi); list
     * (boleh kosong) = pendamping diganti persis dengan isi list ini.
     */
    private List<String> coLecturerIds;

    /** Maksimal dosen per sesi (utama + pendamping), sama dengan batas Lecturer Count course. */
    public static final int MAX_LECTURERS = 3;

    public LectureDTO(String day, String scheduleId, String lecturerId, String roomId,
            List<LectureSplitDTO> lectureSplitDatas, List<LectureMergeDTO> lectureMergeIds) {
        this(day, scheduleId, lecturerId, roomId, lectureSplitDatas, lectureMergeIds, null);
    }

    public void checkDTO() {
        trim();
        if (this.day == null)
            throw new IllegalArgumentException("Day Cannot Be NULL");
        if (this.scheduleId == null)
            throw new IllegalArgumentException("Schedule ID Cannot Be NULL");
        if (this.lecturerId == null)
            throw new IllegalArgumentException("Lecturer ID Cannot Be NULL");
        if (this.roomId == null)
            throw new IllegalArgumentException("Room ID Cannot Be NULL");
        if (!Day.checkExist(this.day))
            throw new IllegalArgumentException("Invalid Day");
        if (this.coLecturerIds != null) {
            Set<String> unique = new LinkedHashSet<>();
            for (String id : this.coLecturerIds) {
                if (id == null)
                    throw new IllegalArgumentException("Co-Lecturer ID Cannot Be NULL");
                if (id.equals(this.lecturerId))
                    throw new IllegalArgumentException("The Main Lecturer Cannot Also Be A Co-Lecturer");
                if (!unique.add(id))
                    throw new IllegalArgumentException("Co-Lecturers Cannot Contain Duplicates");
            }
            if (unique.size() + 1 > MAX_LECTURERS)
                throw new IllegalArgumentException("A Session Can Have At Most " + MAX_LECTURERS + " Lecturers");
        }
    }

    public void trim() {
        this.day = Optional.ofNullable(this.day).map(String::trim).filter(s -> !s.isBlank()).orElse(null);
        this.scheduleId = Optional.ofNullable(this.scheduleId).map(String::trim).filter(s -> !s.isBlank()).orElse(null);
        this.lecturerId = Optional.ofNullable(this.lecturerId).map(String::trim).filter(s -> !s.isBlank()).orElse(null);
        this.roomId = Optional.ofNullable(this.roomId).map(String::trim).filter(s -> !s.isBlank()).orElse(null);
        if (this.coLecturerIds != null)
            this.coLecturerIds = this.coLecturerIds.stream()
                    .map(id -> Optional.ofNullable(id).map(String::trim).filter(s -> !s.isBlank()).orElse(null))
                    .collect(Collectors.toCollection(ArrayList::new));
    }

}
