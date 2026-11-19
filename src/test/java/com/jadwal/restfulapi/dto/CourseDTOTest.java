package com.jadwal.restfulapi.dto;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.List;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class CourseDTOTest {

    private CourseDTO valid() {
        return new CourseDTO(" Algoritma ", 3, 1, 40, false, true, false, " cat ", " ", List.of());
    }

    @Test
    @DisplayName("a valid course passes and is trimmed; blank sub major becomes null")
    void validCourse() {
        CourseDTO dto = valid();
        assertThatCode(() -> dto.checkDTO(false)).doesNotThrowAnyException();
        assertThat(dto.getName()).isEqualTo("Algoritma");
        assertThat(dto.getCategoryId()).isEqualTo("cat");
        assertThat(dto.getSubMajorId()).isNull();
    }

    @Test
    @DisplayName("category is required except for Prodi Admins (forced to their prodi)")
    void category() {
        CourseDTO dto = valid();
        dto.setCategoryId(null);
        assertThatThrownBy(() -> dto.checkDTO(false)).hasMessage("Category ID Cannot Be NULL");
        assertThatCode(() -> dto.checkDTO(true)).doesNotThrowAnyException();
    }

    @Test
    @DisplayName("SKS 1-4, lecturers 1-3, capacity 5-300 (negative numbers no longer slip through)")
    void ranges() {
        for (int sks : new int[] { 0, -1, 5 }) {
            CourseDTO dto = valid();
            dto.setSksCount(sks);
            assertThatThrownBy(() -> dto.checkDTO(false)).hasMessage("SKS Count Must Be Between 1 And 4");
        }
        for (int lecturers : new int[] { 0, -2, 4 }) {
            CourseDTO dto = valid();
            dto.setLecturerCount(lecturers);
            assertThatThrownBy(() -> dto.checkDTO(false)).hasMessage("Lecturer Count Must Be Between 1 And 3");
        }
        for (int capacity : new int[] { 4, 301 }) {
            CourseDTO dto = valid();
            dto.setCapacity(capacity);
            assertThatThrownBy(() -> dto.checkDTO(false)).hasMessage("Capacity Must Be Between 5 And 300");
        }
    }

    @Test
    @DisplayName("isOdd is required; isLab and isInterdiscipline default to false")
    void flags() {
        CourseDTO dto = valid();
        dto.setIsOdd(null);
        assertThatThrownBy(() -> dto.checkDTO(false)).hasMessage("Is Odd Cannot Be NULL");

        CourseDTO defaults = valid();
        defaults.setIsLab(null);
        defaults.setIsInterdiscipline(null);
        defaults.checkDTO(false);
        assertThat(defaults.getIsLab()).isFalse();
        assertThat(defaults.getIsInterdiscipline()).isFalse();
    }

    @Test
    @DisplayName("name is required and at most 50 characters")
    void name() {
        CourseDTO blank = valid();
        blank.setName("  ");
        assertThatThrownBy(() -> blank.checkDTO(false)).hasMessage("Name Cannot Be NULL");
        CourseDTO tooLong = valid();
        tooLong.setName("x".repeat(51));
        assertThatThrownBy(() -> tooLong.checkDTO(false)).hasMessage("Name Exceeded Max Length");
    }
}
