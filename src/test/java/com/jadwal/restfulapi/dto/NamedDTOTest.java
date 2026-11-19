package com.jadwal.restfulapi.dto;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.List;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/** DTO yang hanya berisi nama: Specialization, SubMajor, LabGroup. */
class NamedDTOTest {

    @Test
    @DisplayName("SpecializationDTO: trimmed, required, max 50")
    void specialization() {
        SpecializationDTO dto = new SpecializationDTO("  AI  ");
        dto.checkDTO();
        assertThat(dto.getName()).isEqualTo("AI");
        assertThatThrownBy(() -> new SpecializationDTO(" ").checkDTO()).hasMessage("Name Cannot Be NULL");
        assertThatThrownBy(() -> new SpecializationDTO("x".repeat(51)).checkDTO()).hasMessage("Name Exceeded Max Length");
    }

    @Test
    @DisplayName("SubMajorDTO: trimmed, required, max 50")
    void subMajor() {
        SubMajorDTO dto = new SubMajorDTO(" FSD ");
        dto.checkDTO();
        assertThat(dto.getName()).isEqualTo("FSD");
        assertThatThrownBy(() -> new SubMajorDTO(null).checkDTO()).hasMessage("Name Cannot Be NULL");
        assertThatThrownBy(() -> new SubMajorDTO("x".repeat(51)).checkDTO()).hasMessage("Name Exceeded Max Length");
    }

    @Test
    @DisplayName("LabGroupDTO: trimmed, required, max 50; specializations untouched")
    void labGroup() {
        LabGroupDTO dto = new LabGroupDTO(" Lab A ", List.of("s1"));
        dto.checkDTO();
        assertThat(dto.getName()).isEqualTo("Lab A");
        assertThat(dto.getSpecializations()).containsExactly("s1");
        assertThatThrownBy(() -> new LabGroupDTO("", List.of()).checkDTO()).hasMessage("Name Cannot Be NULL");
        assertThatThrownBy(() -> new LabGroupDTO("x".repeat(51), List.of()).checkDTO())
                .hasMessage("Name Exceeded Max Length");
    }
}
