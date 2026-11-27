package com.jadwal.restfulapi.service;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.jadwal.restfulapi.model.Course;

import jakarta.persistence.EntityManager;

/**
 * Menjelaskan KENAPA generate tidak menghasilkan jadwal sama sekali, dengan
 * memeriksa syarat-syarat yang dipakai generator (startgenerate-service):
 *
 *   - course aktif semester itu (isActive, isOdd, category & submajor belum dihapus)
 *   - dosen aktif (category belum dihapus) dan ruangan non-lab
 *   - course hanya bisa diajar dosen yang punya minimal satu spesialisasi yang
 *     SAMA dengan course itu (course tanpa spesialisasi = tidak ada dosen cocok)
 *   - course lab butuh lab yang spesialisasinya beririsan dengan course
 *
 * Hasilnya ditempel di pesan "Generation Produced No Schedule" yang
 * di-broadcast ke frontend, supaya BAA tahu apa yang harus dilengkapi tanpa
 * membuka log generator.
 */
@Service
public class GenerationDiagnosticService {

    static final String REASON_NO_FREE_SLOT = "No Free Lecturer, Room And Time Slot Combination Was Found";

    @Autowired
    private EntityManager entityManager;

    @Transactional(readOnly = true)
    public List<String> explainEmptyGeneration(boolean isOdd) {
        List<String> reasons = new ArrayList<>();
        String semester = isOdd ? "Odd" : "Even";

        List<Course> courses = entityManager.createQuery(
                "SELECT c FROM Course c LEFT JOIN c.subMajorId s "
                        + "WHERE c.deletedAt IS NULL AND c.isActive = true AND c.isOdd = :isOdd "
                        + "AND c.categoryId.deletedAt IS NULL AND (s IS NULL OR s.deletedAt IS NULL)",
                Course.class)
                .setParameter("isOdd", isOdd)
                .getResultList();

        long lecturerCount = entityManager.createQuery(
                "SELECT COUNT(l) FROM Lecturer l "
                        + "WHERE l.deletedAt IS NULL AND l.isActive = true AND l.categoryId.deletedAt IS NULL",
                Long.class).getSingleResult();

        long roomCount = entityManager.createQuery(
                "SELECT COUNT(r) FROM Room r WHERE r.deletedAt IS NULL AND r.labGroupId IS NULL",
                Long.class).getSingleResult();

        if (courses.isEmpty())
            reasons.add("No Active " + semester + " Semester Courses");
        if (lecturerCount == 0)
            reasons.add("No Active Lecturers");
        if (roomCount == 0)
            reasons.add("No Rooms (Non-Lab) Available");
        if (!reasons.isEmpty())
            return reasons;

        Map<String, Set<String>> courseSpecs = new HashMap<>();
        for (Object[] row : entityManager.createQuery(
                "SELECT cs.courseId.id, cs.specializationId.id FROM CourseSpecialization cs", Object[].class)
                .getResultList())
            courseSpecs.computeIfAbsent((String) row[0], k -> new HashSet<>()).add((String) row[1]);

        Set<String> lecturerSpecs = new HashSet<>(entityManager.createQuery(
                "SELECT DISTINCT ls.specializationId.id FROM LecturerSpecialization ls "
                        + "WHERE ls.lecturerId.deletedAt IS NULL AND ls.lecturerId.isActive = true "
                        + "AND ls.lecturerId.categoryId.deletedAt IS NULL",
                String.class).getResultList());

        Set<String> labSpecs = new HashSet<>(entityManager.createQuery(
                "SELECT DISTINCT ls.specializationId.id FROM LabSpecialization ls, Room r "
                        + "WHERE r.labGroupId = ls.labGroupId AND r.deletedAt IS NULL "
                        + "AND ls.labGroupId.deletedAt IS NULL",
                String.class).getResultList());

        int withoutSpecialization = 0;
        int withoutLecturer = 0;
        int labWithoutLab = 0;
        for (Course course : courses) {
            Set<String> specs = courseSpecs.getOrDefault(course.getId(), Set.of());
            if (specs.isEmpty()) {
                withoutSpecialization++;
            } else if (specs.stream().noneMatch(lecturerSpecs::contains)) {
                withoutLecturer++;
            }
            if (Boolean.TRUE.equals(course.getIsLab()) && specs.stream().noneMatch(labSpecs::contains))
                labWithoutLab++;
        }

        int total = courses.size();
        if (withoutSpecialization > 0)
            reasons.add(withoutSpecialization + " Of " + total + " " + semester
                    + " Semester Courses Have No Specialization");
        if (withoutLecturer > 0)
            reasons.add(withoutLecturer + " Of " + total
                    + " Courses Have No Active Lecturer With A Matching Specialization");
        if (labWithoutLab > 0)
            reasons.add(labWithoutLab + " Lab Course" + (labWithoutLab == 1 ? " Has" : "s Have")
                    + " No Lab With A Matching Specialization");
        if (reasons.isEmpty())
            reasons.add(REASON_NO_FREE_SLOT);
        return reasons;
    }
}
