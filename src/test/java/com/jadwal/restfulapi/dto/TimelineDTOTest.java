package com.jadwal.restfulapi.dto;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/** DTO edit timeline: LectureDTO, LectureSplitDTO, LectureMergeDTO. */
class TimelineDTOTest {

    @Test
    @DisplayName("LectureDTO requires day, schedule, lecturer and room, and a real weekday")
    void lecture() {
        assertThatCode(() -> new LectureDTO(" monday ", "s", "l", "r", null, null).checkDTO()).doesNotThrowAnyException();
        assertThatThrownBy(() -> new LectureDTO(null, "s", "l", "r", null, null).checkDTO()).hasMessage("Day Cannot Be NULL");
        assertThatThrownBy(() -> new LectureDTO("Monday", " ", "l", "r", null, null).checkDTO())
                .hasMessage("Schedule ID Cannot Be NULL");
        assertThatThrownBy(() -> new LectureDTO("Monday", "s", null, "r", null, null).checkDTO())
                .hasMessage("Lecturer ID Cannot Be NULL");
        assertThatThrownBy(() -> new LectureDTO("Monday", "s", "l", null, null, null).checkDTO())
                .hasMessage("Room ID Cannot Be NULL");
        assertThatThrownBy(() -> new LectureDTO("Sunday", "s", "l", "r", null, null).checkDTO()).hasMessage("Invalid Day");
    }

    @Test
    @DisplayName("LectureSplitDTO requires all fields and 1-4 SKS")
    void split() {
        assertThatCode(() -> new LectureSplitDTO("s", "Friday", "r", 2).checkDTO()).doesNotThrowAnyException();
        assertThatThrownBy(() -> new LectureSplitDTO("s", "Friday", "r", 0).checkDTO())
                .hasMessage("SKS Must Be Greater Than 0");
        assertThatThrownBy(() -> new LectureSplitDTO("s", "Friday", "r", 5).checkDTO())
                .hasMessage("SKS Must Be Less Than or Equal To 4");
        assertThatThrownBy(() -> new LectureSplitDTO("s", "Holiday", "r", 1).checkDTO()).hasMessage("Invalid Day");
        assertThatThrownBy(() -> new LectureSplitDTO(null, "Friday", "r", 1).checkDTO())
                .hasMessage("Schedule ID Cannot Be NULL");
        assertThatThrownBy(() -> new LectureSplitDTO("s", "Friday", " ", 1).checkDTO()).hasMessage("Room ID Cannot Be NULL");
    }

    @Test
    @DisplayName("LectureMergeDTO requires a lecture id (trimmed)")
    void merge() {
        LectureMergeDTO dto = new LectureMergeDTO(" id ");
        dto.checkDTO();
        assertThat(dto.getLectureId()).isEqualTo("id");
        assertThatThrownBy(() -> new LectureMergeDTO(" ").checkDTO()).hasMessage("Lecture ID Cannot Be NULL");
    }
}
