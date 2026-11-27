package com.jadwal.restfulapi.repository;

import java.util.List;
import java.util.Optional;

import org.springframework.data.jpa.repository.JpaRepository;

import com.jadwal.restfulapi.model.AcademicPeriod;

public interface AcademicPeriodRepository extends JpaRepository<AcademicPeriod, String> {
    Optional<AcademicPeriod> findByIdAndDeletedAtIsNull(String id);

    List<AcademicPeriod> findAllByDeletedAtIsNull();

    boolean existsByAcademicYearAndIsOddAndDeletedAtIsNull(int academicYear, Boolean isOdd);

    boolean existsByAcademicYearAndIsOddAndDeletedAtIsNullAndIdIsNot(int academicYear, Boolean isOdd, String id);

    long countByDeletedAtIsNull();
}
