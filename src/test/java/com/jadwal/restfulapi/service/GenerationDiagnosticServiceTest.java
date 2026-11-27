package com.jadwal.restfulapi.service;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.LocalDateTime;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.transaction.annotation.Transactional;

import com.jadwal.restfulapi.model.Category;
import com.jadwal.restfulapi.model.Course;
import com.jadwal.restfulapi.model.LabGroup;
import com.jadwal.restfulapi.model.Lecturer;
import com.jadwal.restfulapi.model.Specialization;
import com.jadwal.restfulapi.model.User;
import com.jadwal.restfulapi.model.enums.Role;
import com.jadwal.restfulapi.repository.CourseRepository;
import com.jadwal.restfulapi.repository.LecturerRepository;
import com.jadwal.restfulapi.support.TestData;

import jakarta.persistence.EntityManager;

/** Alasan "no schedule" dihitung dari data sungguhan (H2), dengan aturan yang sama seperti generator. */
@SpringBootTest
@Transactional
class GenerationDiagnosticServiceTest {

    @Autowired private GenerationDiagnosticService diagnosticService;
    @Autowired private TestData data;
    @Autowired private CourseRepository courseRepository;
    @Autowired private LecturerRepository lecturerRepository;
    @Autowired private EntityManager entityManager;

    private User admin;
    private Category prodi;

    @BeforeEach
    void setUp() {
        admin = data.user(Role.SUPERADMIN, "diag-admin");
        prodi = data.category("Informatika Diag", true, admin);
    }

    private void flush() {
        entityManager.flush();
        entityManager.clear();
    }

    @Test
    @DisplayName("missing basics: no courses for the semester, no lecturers, no rooms")
    void missingBasics() {
        Course evenCourse = data.course("Even Only", 3, false, prodi, admin);
        evenCourse.setIsOdd(false);
        courseRepository.save(evenCourse);
        flush();

        assertThat(diagnosticService.explainEmptyGeneration(true)).containsExactly(
                "No Active Odd Semester Courses", "No Active Lecturers", "No Rooms (Non-Lab) Available");
    }

    @Test
    @DisplayName("specialization gaps: no specialization, no matching lecturer, lab course without a matching lab")
    void specializationGaps() {
        data.room("R-Diag", admin);
        Specialization web = data.specialization("Web Diag", admin);
        Specialization network = data.specialization("Network Diag", admin);

        data.course("Tanpa Spesialisasi", 3, false, prodi, admin);
        Course unmatched = data.course("Jaringan Lanjut", 3, false, prodi, admin);
        data.link(unmatched, network);
        Course matchedLab = data.course("Praktikum Web", 1, true, prodi, admin);
        data.link(matchedLab, web);

        Lecturer lecturer = data.lecturer("Dosen Web", prodi, admin);
        data.link(lecturer, web);
        // dosen non-aktif tidak dihitung walau spesialisasinya cocok
        Lecturer inactive = data.lecturer("Dosen Jaringan Cuti", prodi, admin);
        inactive.setIsActive(false);
        lecturerRepository.save(inactive);
        data.link(inactive, network);
        // lab dengan spesialisasi lain -> Praktikum Web tetap tidak punya lab
        LabGroup lab = data.lab("Lab Jaringan Diag", admin, network);
        data.room("Lab-Diag", 30, lab, admin);
        flush();

        assertThat(diagnosticService.explainEmptyGeneration(true)).containsExactly(
                "1 Of 3 Odd Semester Courses Have No Specialization",
                "1 Of 3 Courses Have No Active Lecturer With A Matching Specialization",
                "1 Lab Course Has No Lab With A Matching Specialization");
    }

    @Test
    @DisplayName("complete data: falls back to the no-free-slot reason; deleted courses are ignored")
    void completeDataFallsBack() {
        data.room("R-Diag", admin);
        Specialization web = data.specialization("Web Diag", admin);
        Course course = data.course("Pemrograman Web", 3, false, prodi, admin);
        data.link(course, web);
        Lecturer lecturer = data.lecturer("Dosen Web", prodi, admin);
        data.link(lecturer, web);
        Course deleted = data.course("Dihapus", 3, false, prodi, admin);
        deleted.setDeletedAt(LocalDateTime.now());
        courseRepository.save(deleted);
        flush();

        assertThat(diagnosticService.explainEmptyGeneration(true))
                .containsExactly(GenerationDiagnosticService.REASON_NO_FREE_SLOT);
    }
}
