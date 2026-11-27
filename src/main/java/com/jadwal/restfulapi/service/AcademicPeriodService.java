package com.jadwal.restfulapi.service;

import java.time.LocalDateTime;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import org.springframework.stereotype.Service;

import com.jadwal.restfulapi.dto.AcademicPeriodDTO;
import com.jadwal.restfulapi.model.AcademicPeriod;
import com.jadwal.restfulapi.model.User;
import com.jadwal.restfulapi.repository.AcademicPeriodRepository;

import lombok.RequiredArgsConstructor;

@Service
@RequiredArgsConstructor
public class AcademicPeriodService {

    /** Terbaru dulu: tahun menurun, lalu Even (semester kedua) sebelum Odd. */
    public static final Comparator<AcademicPeriod> NEWEST_FIRST = Comparator
            .comparingInt(AcademicPeriod::getAcademicYear).reversed()
            .thenComparing(p -> Boolean.TRUE.equals(p.getIsOdd()));

    private final AcademicPeriodRepository academicPeriodRepository;

    public Optional<AcademicPeriod> findById(String id) {
        if (id == null || id.isBlank())
            return Optional.empty();
        return academicPeriodRepository.findByIdAndDeletedAtIsNull(id);
    }

    public List<AcademicPeriod> findAll() {
        return academicPeriodRepository.findAllByDeletedAtIsNull().stream().sorted(NEWEST_FIRST).toList();
    }

    public boolean exists(AcademicPeriodDTO dto) {
        return academicPeriodRepository.existsByAcademicYearAndIsOddAndDeletedAtIsNull(dto.getAcademicYear(),
                dto.getIsOdd());
    }

    public boolean existsOther(AcademicPeriodDTO dto, String id) {
        return academicPeriodRepository.existsByAcademicYearAndIsOddAndDeletedAtIsNullAndIdIsNot(
                dto.getAcademicYear(), dto.getIsOdd(), id);
    }

    public AcademicPeriod create(AcademicPeriodDTO dto, User user) {
        AcademicPeriod period = new AcademicPeriod();
        period.setAcademicYear(dto.getAcademicYear());
        period.setIsOdd(dto.getIsOdd());
        period.setCreatedBy(user);
        period.setEditedBy(user);
        period.setCreatedAt(LocalDateTime.now());
        period.setUpdatedAt(LocalDateTime.now());
        return academicPeriodRepository.save(period);
    }

    public AcademicPeriod edit(AcademicPeriod period, AcademicPeriodDTO dto, User user) {
        period.setAcademicYear(dto.getAcademicYear());
        period.setIsOdd(dto.getIsOdd());
        period.setEditedBy(user);
        period.setUpdatedAt(LocalDateTime.now());
        return academicPeriodRepository.save(period);
    }

    public void delete(AcademicPeriod period) {
        period.setDeletedAt(LocalDateTime.now());
        academicPeriodRepository.save(period);
    }

    public Map<String, Object> toResponse(AcademicPeriod period) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("id", period.getId());
        body.put("academicYear", period.getAcademicYear());
        body.put("isOdd", period.getIsOdd());
        body.put("semester", period.getSemester());
        body.put("label", period.getLabel());
        body.put("createdAt", period.getCreatedAt());
        body.put("updatedAt", period.getUpdatedAt());
        return body;
    }
}
