package com.jadwal.restfulapi.dto;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.Arrays;
import java.util.List;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class LecturerDTOTest {

    private LecturerDTO valid() {
        return new LecturerDTO(" Budi ", true, false, " islam ", "cat", List.of(), List.of());
    }

    @Test
    @DisplayName("a valid lecturer passes; religion is case-insensitive")
    void validLecturer() {
        LecturerDTO dto = valid();
        assertThatCode(() -> dto.checkDTO(false)).doesNotThrowAnyException();
        assertThat(dto.getName()).isEqualTo("Budi");
        assertThat(dto.getReligion()).isEqualTo("islam");
    }

    @Test
    @DisplayName("name, category (non-Prodi Admin), religion and gender are required")
    void required() {
        LecturerDTO noName = valid();
        noName.setName(null);
        assertThatThrownBy(() -> noName.checkDTO(false)).hasMessage("Name Cannot Be NULL");
        LecturerDTO noCategory = valid();
        noCategory.setCategoryId(" ");
        assertThatThrownBy(() -> noCategory.checkDTO(false)).hasMessage("Category ID Cannot Be NULL");
        assertThatCode(() -> noCategory.checkDTO(true)).doesNotThrowAnyException();
        LecturerDTO badReligion = valid();
        badReligion.setReligion("Jedi");
        assertThatThrownBy(() -> badReligion.checkDTO(false)).hasMessage("Invalid Religion: Jedi");
        LecturerDTO noGender = valid();
        noGender.setIsMale(null);
        assertThatThrownBy(() -> noGender.checkDTO(false)).hasMessage("Is Male Cannot Be NULL");
    }

    @Test
    @DisplayName("isInterdiscipline defaults to false")
    void defaults() {
        LecturerDTO dto = valid();
        dto.setIsInterdiscipline(null);
        dto.checkDTO(false);
        assertThat(dto.getIsInterdiscipline()).isFalse();
    }

    @Test
    @DisplayName("schedule entries need a valid weekday and a schedule list; blank ids are dropped")
    void schedules() {
        LecturerScheduleDTO ok = new LecturerScheduleDTO(" monday ", Arrays.asList(" s1 ", " ", "s2"));
        ok.checkDTO();
        assertThat(ok.getScheduleIds()).containsExactly("s1", "s2");

        assertThatThrownBy(() -> new LecturerScheduleDTO("Saturday", List.of("s1")).checkDTO())
                .hasMessage("Invalid Day: Saturday");
        assertThatThrownBy(() -> new LecturerScheduleDTO(null, List.of("s1")).checkDTO())
                .hasMessage("Day Cannot Be NULL");
    }
}
