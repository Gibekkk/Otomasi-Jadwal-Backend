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
    @DisplayName("LectureDTO co-lecturers: optional, trimmed, no blanks / duplicates / main lecturer, at most 3 lecturers")
    void coLecturers() {
        LectureDTO dto = new LectureDTO("Monday", "s", "l", "r", null, null, java.util.List.of(" c1 ", "c2"));
        assertThatCode(dto::checkDTO).doesNotThrowAnyException();
        org.assertj.core.api.Assertions.assertThat(dto.getCoLecturerIds()).containsExactly("c1", "c2");

        assertThatCode(() -> new LectureDTO("Monday", "s", "l", "r", null, null, null).checkDTO())
                .doesNotThrowAnyException();
        assertThatCode(() -> new LectureDTO("Monday", "s", "l", "r", null, null, java.util.List.of()).checkDTO())
                .doesNotThrowAnyException();
        assertThatThrownBy(() -> new LectureDTO("Monday", "s", "l", "r", null, null, java.util.List.of(" ")).checkDTO())
                .hasMessage("Co-Lecturer ID Cannot Be NULL");
        assertThatThrownBy(() -> new LectureDTO("Monday", "s", "l", "r", null, null, java.util.List.of("l")).checkDTO())
                .hasMessage("The Main Lecturer Cannot Also Be A Co-Lecturer");
        assertThatThrownBy(() -> new LectureDTO("Monday", "s", "l", "r", null, null, java.util.List.of("c", "c ")).checkDTO())
                .hasMessage("Co-Lecturers Cannot Contain Duplicates");
        assertThatThrownBy(() -> new LectureDTO("Monday", "s", "l", "r", null, null,
                java.util.List.of("a", "b", "c")).checkDTO())
                .hasMessage("A Session Can Have At Most 3 Lecturers");
    }

    @Test
    @DisplayName("BlockedTimeDTO: trimmed name up to 50 chars, at least one valid day, both slots")
    void blockedTime() {
        com.jadwal.restfulapi.dto.BlockedTimeDTO dto = new com.jadwal.restfulapi.dto.BlockedTimeDTO(
                " Ibadah ", java.util.List.of(" friday", "Monday", "FRIDAY"), " s1 ", "s2");
        assertThatCode(dto::checkDTO).doesNotThrowAnyException();
        org.assertj.core.api.Assertions.assertThat(dto.getName()).isEqualTo("Ibadah");
        org.assertj.core.api.Assertions.assertThat(dto.toDays()).containsExactly(
                com.jadwal.restfulapi.model.enums.Day.MONDAY, com.jadwal.restfulapi.model.enums.Day.FRIDAY);
        org.assertj.core.api.Assertions.assertThat(dto.getStartScheduleId()).isEqualTo("s1");

        assertThatThrownBy(() -> new com.jadwal.restfulapi.dto.BlockedTimeDTO("x".repeat(51),
                java.util.List.of("Monday"), "a", "b").checkDTO())
                .hasMessage("Name Cannot Be Longer Than 50 Characters");
        assertThatThrownBy(() -> new com.jadwal.restfulapi.dto.BlockedTimeDTO("x", null, "a", "b").checkDTO())
                .hasMessage("Days Cannot Be Empty");
        assertThatThrownBy(() -> new com.jadwal.restfulapi.dto.BlockedTimeDTO("x",
                java.util.Arrays.asList("Monday", null), "a", "b").checkDTO())
                .hasMessage("Day Cannot Be NULL");
        assertThatThrownBy(() -> new com.jadwal.restfulapi.dto.BlockedTimeDTO("x",
                java.util.List.of("Monday"), "a", " ").checkDTO())
                .hasMessage("End Schedule ID Cannot Be NULL");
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
