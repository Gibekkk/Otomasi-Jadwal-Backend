package com.jadwal.restfulapi.dto;

import lombok.Setter;

import java.util.Optional;

import com.jadwal.restfulapi.model.enums.Day;

import lombok.AllArgsConstructor;
import lombok.Getter;
import lombok.NoArgsConstructor;

@Setter
@Getter
@NoArgsConstructor
@AllArgsConstructor
public class LectureSplitDTO {
    private String scheduleId;
    private String day;
    private String roomId;
    private int sks;

    public void checkDTO() {
        trim();
        if (this.scheduleId == null)
            throw new IllegalArgumentException("Schedule ID Cannot Be NULL");
        if (this.day == null)
            throw new IllegalArgumentException("Day Cannot Be NULL");
        if (this.roomId == null)
            throw new IllegalArgumentException("Room ID Cannot Be NULL");
        if (!Day.checkExist(this.day))
            throw new IllegalArgumentException("Invalid Day");
        if (this.sks <= 0)
            throw new IllegalArgumentException("SKS Must Be Greater Than 0");
        if (this.sks > 4)
            throw new IllegalArgumentException("SKS Must Be Less Than or Equal To 4");
    }

    public void trim() {
        this.scheduleId = Optional.ofNullable(this.scheduleId).map(String::trim).filter(s -> !s.isBlank()).orElse(null);
        this.day = Optional.ofNullable(this.day).map(String::trim).filter(s -> !s.isBlank()).orElse(null);
        this.roomId = Optional.ofNullable(this.roomId).map(String::trim).filter(s -> !s.isBlank()).orElse(null);
    }

}
