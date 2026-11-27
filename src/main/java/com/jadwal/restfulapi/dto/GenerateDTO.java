package com.jadwal.restfulapi.dto;

import lombok.Setter;

import lombok.AllArgsConstructor;
import lombok.Getter;
import lombok.NoArgsConstructor;

@Setter
@Getter
@NoArgsConstructor
@AllArgsConstructor
public class GenerateDTO {

    /** Periode yang dipilih dari dropdown (GET /academicPeriod). Wajib. */
    private String academicPeriodId;

    // Diisi server dari periode yang dipilih; nilai kiriman client diabaikan.
    private int academicYear;
    private Boolean isOdd;

}
