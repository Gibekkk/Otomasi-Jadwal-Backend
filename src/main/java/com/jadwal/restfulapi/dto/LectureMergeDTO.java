package com.jadwal.restfulapi.dto;

import lombok.Setter;

import java.util.Optional;

import lombok.AllArgsConstructor;
import lombok.Getter;
import lombok.NoArgsConstructor;

@Setter
@Getter
@NoArgsConstructor
@AllArgsConstructor
public class LectureMergeDTO {
    private String lectureId;

    public void checkDTO() {
        trim();
        if (this.lectureId == null)
            throw new IllegalArgumentException("Lecture ID Cannot Be NULL");
    }

    public void trim() {
        this.lectureId = Optional.ofNullable(this.lectureId).map(String::trim).filter(s -> !s.isBlank()).orElse(null);
    }

}
