package com.jadwal.restfulapi.dto;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class AcademicPeriodDTOTest {

    @ParameterizedTest
    @ValueSource(ints = { 2000, 2026, 2100 })
    @DisplayName("years 2000..2100 with a semester are valid")
    void validYears(int year) {
        assertThatCode(() -> new AcademicPeriodDTO(year, true).checkDTO()).doesNotThrowAnyException();
    }

    @ParameterizedTest
    @ValueSource(ints = { 0, 1999, 2101 })
    @DisplayName("years outside 2000..2100 are rejected")
    void invalidYears(int year) {
        assertThatThrownBy(() -> new AcademicPeriodDTO(year, false).checkDTO())
                .hasMessage("Academic Year Must Be Between 2000 And 2100");
    }

    @Test
    @DisplayName("year and semester are both required")
    void requiredFields() {
        assertThatThrownBy(() -> new AcademicPeriodDTO(null, true).checkDTO())
                .hasMessage("Academic Year Cannot Be NULL");
        assertThatThrownBy(() -> new AcademicPeriodDTO(2026, null).checkDTO())
                .hasMessage("Is Odd Cannot Be NULL");
    }
}
