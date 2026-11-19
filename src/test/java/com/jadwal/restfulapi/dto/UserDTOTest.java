package com.jadwal.restfulapi.dto;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class UserDTOTest {

    @Test
    @DisplayName("valid registration passes and is trimmed; blank prodi becomes null")
    void valid() {
        UserDTO dto = new UserDTO(" Ana ", "BAA Admin", "  ", " ana ", " pw ");
        assertThatCode(() -> dto.checkDTO(true)).doesNotThrowAnyException();
        assertThat(dto.getUsername()).isEqualTo("ana");
        assertThat(dto.getProdiId()).isNull();
        assertThat(dto.getPassword()).isEqualTo("pw");
    }

    @Test
    @DisplayName("required fields, username length and role are validated; password only on registration")
    void invalid() {
        assertThatThrownBy(() -> new UserDTO("A", "BAA Admin", null, null, "pw").checkDTO(true))
                .hasMessage("Username Cannot Be NULL");
        assertThatThrownBy(() -> new UserDTO(null, "BAA Admin", null, "ana", "pw").checkDTO(true))
                .hasMessage("Name Cannot Be NULL");
        assertThatThrownBy(() -> new UserDTO("A", null, null, "ana", "pw").checkDTO(true))
                .hasMessage("Role Cannot Be NULL");
        assertThatThrownBy(() -> new UserDTO("A", "Boss", null, "ana", "pw").checkDTO(true))
                .hasMessage("Invalid Role: Boss");
        assertThatThrownBy(() -> new UserDTO("A", "BAA Admin", null, "an", "pw").checkDTO(true))
                .hasMessageContaining("Between 3 To 15");
        assertThatThrownBy(() -> new UserDTO("A", "BAA Admin", null, "a".repeat(16), "pw").checkDTO(true))
                .hasMessageContaining("Between 3 To 15");
        assertThatThrownBy(() -> new UserDTO("A".repeat(51), "BAA Admin", null, "ana", "pw").checkDTO(true))
                .hasMessage("Name Exceeded Max Length");
        assertThatThrownBy(() -> new UserDTO("A", "BAA Admin", null, "ana", null).checkDTO(true))
                .hasMessage("Password Cannot Be NULL");
        assertThatCode(() -> new UserDTO("A", "BAA Admin", null, "ana", null).checkDTO(false)).doesNotThrowAnyException();
    }
}
