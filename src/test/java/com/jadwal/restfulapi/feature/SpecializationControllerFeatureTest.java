package com.jadwal.restfulapi.feature;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.hasItem;
import static org.hamcrest.Matchers.not;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.Map;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import com.jadwal.restfulapi.model.Category;
import com.jadwal.restfulapi.model.Course;
import com.jadwal.restfulapi.model.LabGroup;
import com.jadwal.restfulapi.model.Lecturer;
import com.jadwal.restfulapi.model.Specialization;
import com.jadwal.restfulapi.model.User;
import com.jadwal.restfulapi.model.enums.Role;
import com.jadwal.restfulapi.repository.CourseRepository;
import com.jadwal.restfulapi.repository.LabGroupRepository;
import com.jadwal.restfulapi.repository.LecturerRepository;
import com.jadwal.restfulapi.repository.SpecializationRepository;
import com.jadwal.restfulapi.support.FeatureTestSupport;

/** {@code /api/v1/specialization}: baca semua admin, tulis semua kecuali PM Admin. */
class SpecializationControllerFeatureTest extends FeatureTestSupport {

    private static final String URL = "/api/v1/specialization";

    @Autowired private SpecializationRepository specializationRepository;
    @Autowired private CourseRepository courseRepository;
    @Autowired private LecturerRepository lecturerRepository;
    @Autowired private LabGroupRepository labGroupRepository;

    private User admin;
    private String superToken;
    private String pmToken;
    private String prodiToken;
    private String ntHumToken;
    private Specialization networking;

    @BeforeEach
    void setUp() {
        admin = data.user(Role.SUPERADMIN, "spc-super");
        superToken = data.token(admin);
        pmToken = data.tokenFor(Role.PM, "spc-pm", null);
        prodiToken = data.tokenFor(Role.PRODI, "spc-prodi", data.category("Spc Prodi", admin));
        ntHumToken = data.tokenFor(Role.NTHUM, "spc-nthum", null);
        networking = data.specialization("Networking SP", admin);
    }

    @Test
    @DisplayName("GET /specialization and /{id} are readable by every admin role, including PM")
    void read() throws Exception {
        for (String token : new String[] { superToken, pmToken, prodiToken, ntHumToken }) {
            getAs(token, URL).andExpect(status().isOk()).andExpect(jsonPath("$[*].name", hasItem("Networking SP")));
        }
        getAs(pmToken, URL + "/" + networking.getId()).andExpect(status().isOk());
        getAs(pmToken, URL + "/nope").andExpect(status().isNotFound())
                .andExpect(jsonPath("$.message").value("Specialization Not Found"));
        getAs(null, URL).andExpect(status().isUnauthorized());
    }

    @Test
    @DisplayName("POST / PUT /specialization: create, rename, duplicates rejected, PM forbidden")
    void createAndEdit() throws Exception {
        postAs(prodiToken, URL, Map.of("name", "AI SP")).andExpect(status().isOk())
                .andExpect(jsonPath("$.name").value("AI SP"));
        postAs(ntHumToken, URL, Map.of("name", "Networking SP")).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("Name Already Exist"));
        postAs(pmToken, URL, Map.of("name", "PM SP")).andExpect(status().isForbidden());
        postAs(superToken, URL, Map.of("name", "")).andExpect(status().isBadRequest());

        putAs(superToken, URL + "/" + networking.getId(), Map.of("name", "Jaringan SP")).andExpect(status().isOk());
        assertThat(specializationRepository.findById(networking.getId()).orElseThrow().getName()).isEqualTo("Jaringan SP");
        putAs(superToken, URL + "/" + networking.getId(), Map.of("name", "AI SP")).andExpect(status().isBadRequest());
        putAs(superToken, URL + "/nope", Map.of("name", "X SP")).andExpect(status().isNotFound());
        putAs(pmToken, URL + "/" + networking.getId(), Map.of("name", "X SP")).andExpect(status().isForbidden());
    }

    @Test
    @DisplayName("DELETE /specialization/{id} soft deletes it and unlinks it from courses, lecturers and labs")
    void deleteUnlinksEverywhere() throws Exception {
        Category category = data.category("Spc Cat", admin);
        Course course = data.course("Kursus SP", 2, false, category, admin);
        data.link(course, networking);
        Lecturer lecturer = data.lecturer("Dosen SP", category, admin);
        data.link(lecturer, networking);
        LabGroup lab = data.lab("Lab SP", admin, networking);

        deleteAs(superToken, URL + "/" + networking.getId()).andExpect(status().isOk())
                .andExpect(jsonPath("$.message").value("Specialization Deleted Successfully"));

        assertThat(specializationRepository.findById(networking.getId()).orElseThrow().getDeletedAt()).isNotNull();
        assertThat(courseRepository.findById(course.getId()).orElseThrow().getCourseSpecializations()).isEmpty();
        assertThat(lecturerRepository.findById(lecturer.getId()).orElseThrow().getLecturerSpecializations()).isEmpty();
        assertThat(labGroupRepository.findById(lab.getId()).orElseThrow().getLabSpecializations()).isEmpty();
        getAs(superToken, URL).andExpect(jsonPath("$[*].name", not(hasItem("Networking SP"))));
        deleteAs(pmToken, URL + "/" + networking.getId()).andExpect(status().isForbidden());
    }
}
