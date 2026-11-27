package com.jadwal.restfulapi.dto;

import lombok.AllArgsConstructor;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

@Setter
@Getter
@NoArgsConstructor
@AllArgsConstructor
public class AcademicPeriodDTO {

    public static final int MIN_YEAR = 2000;
    public static final int MAX_YEAR = 2100;

    /** Tahun awal tahun ajaran, mis. 2026 untuk 2026/2027. */
    private Integer academicYear;
    private Boolean isOdd;

    public void checkDTO() {
        if (this.academicYear == null)
            throw new IllegalArgumentException("Academic Year Cannot Be NULL");
        if (this.academicYear < MIN_YEAR || this.academicYear > MAX_YEAR)
            throw new IllegalArgumentException("Academic Year Must Be Between " + MIN_YEAR + " And " + MAX_YEAR);
        if (this.isOdd == null)
            throw new IllegalArgumentException("Is Odd Cannot Be NULL");
    }
}
