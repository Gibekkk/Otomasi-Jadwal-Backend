package com.jadwal.restfulapi.dto;

import lombok.Setter;

import java.util.Optional;
import java.util.List;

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
    }

    public void trim() {
        this.day = Optional.ofNullable(this.day).map(String::trim).filter(s -> !s.isBlank()).orElse(null);
        this.scheduleId = Optional.ofNullable(this.scheduleId).map(String::trim).filter(s -> !s.isBlank()).orElse(null);
        this.lecturerId = Optional.ofNullable(this.lecturerId).map(String::trim).filter(s -> !s.isBlank()).orElse(null);
        this.roomId = Optional.ofNullable(this.roomId).map(String::trim).filter(s -> !s.isBlank()).orElse(null);
    }

}
