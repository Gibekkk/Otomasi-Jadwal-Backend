package com.jadwal.restfulapi.feature;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsInAnyOrder;
import static org.hamcrest.Matchers.hasItem;
import static org.hamcrest.Matchers.not;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import com.jadwal.restfulapi.model.Category;
import com.jadwal.restfulapi.model.Course;
import com.jadwal.restfulapi.model.CourseSpecialization;
import com.jadwal.restfulapi.model.Specialization;
import com.jadwal.restfulapi.model.SubMajor;
import com.jadwal.restfulapi.model.User;
import com.jadwal.restfulapi.model.enums.Role;
import com.jadwal.restfulapi.repository.CourseRepository;
import com.jadwal.restfulapi.support.FeatureTestSupport;

/**
 * {@code /api/v1/course}: Super & BAA semua kategori, Prodi Admin hanya prodinya
 * (+ melihat mata kuliah interdisiplin), NTHUM hanya Umum / Entrepreneurship.
 */
class CourseControllerFeatureTest extends FeatureTestSupport {

    private static final String URL = "/api/v1/course";

    @Autowired private CourseRepository courseRepository;

    private User admin;
    private String superToken;
    private String baaToken;
    private String prodiToken;
    private String ntHumToken;
    private String pmToken;
    private Category informatika;
    private Category sipil;
    private Category umum;
    private SubMajor fsd;
    private Specialization networking;
    private Course algoritma;       // Informatika
    private Course mekanika;        // Sipil
    private Course fisikaInter;     // Sipil, interdisiplin
    private Course pancasila;       // Umum

    @BeforeEach
    void setUp() {
        admin = data.user(Role.SUPERADMIN, "crs-super");
        superToken = data.token(admin);
        baaToken = data.tokenFor(Role.BAA, "crs-baa", null);
        informatika = data.category("Informatika CR", admin);
        sipil = data.category("Sipil CR", admin);
        umum = data.umum();
        prodiToken = data.tokenFor(Role.PRODI, "crs-prodi", informatika);
        ntHumToken = data.tokenFor(Role.NTHUM, "crs-nthum", null);
        pmToken = data.tokenFor(Role.PM, "crs-pm", null);
        fsd = data.subMajor("FSD CR", informatika, admin);
        networking = data.specialization("Networking CR", admin);

        algoritma = data.course("Algoritma CR", 3, false, informatika, admin);
        mekanika = data.course("Mekanika CR", 2, false, sipil, admin);
        fisikaInter = data.interdisciplineCourse("Fisika CR", sipil, admin);
        pancasila = data.course("Pancasila CR", 2, false, umum, admin);
    }

    private Map<String, Object> body(String name, Category category) {
        Map<String, Object> body = new HashMap<>();
        body.put("name", name);
        body.put("sksCount", 3);
        body.put("lecturerCount", 1);
        body.put("capacity", 40);
        body.put("isInterdiscipline", false);
        body.put("isOdd", true);
        body.put("isLab", false);
        if (category != null)
            body.put("categoryId", category.getId());
        body.put("specializations", List.of());
        return body;
    }

    // ------------------------------------------------------------------ read

    @Test
    @DisplayName("GET /course is scoped per role; PM Admin and anonymous users are rejected")
    void listIsScopedPerRole() throws Exception {
        getAs(superToken, URL).andExpect(status().isOk())
                .andExpect(jsonPath("$[*].name", hasItem("Mekanika CR")));
        getAs(baaToken, URL).andExpect(jsonPath("$[*].name", hasItem("Pancasila CR")));

        getAs(prodiToken, URL).andExpect(status().isOk())
                .andExpect(jsonPath("$[*].name", hasItem("Algoritma CR")))
                .andExpect(jsonPath("$[*].name", hasItem("Fisika CR")))
                .andExpect(jsonPath("$[*].name", not(hasItem("Mekanika CR"))));

        getAs(ntHumToken, URL).andExpect(status().isOk())
                .andExpect(jsonPath("$[*].name", hasItem("Pancasila CR")))
                .andExpect(jsonPath("$[*].name", hasItem("Fisika CR")))
                .andExpect(jsonPath("$[*].name", not(hasItem("Algoritma CR"))));

        getAs(pmToken, URL).andExpect(status().isForbidden());
        getAs(null, URL).andExpect(status().isUnauthorized());
    }

    @Test
    @DisplayName("GET /course/{id}: a Prodi Admin can open their own (non-interdisciplinary) courses and interdisciplinary ones")
    void getByIdMatchesTheList() throws Exception {
        getAs(prodiToken, URL + "/" + algoritma.getId()).andExpect(status().isOk())
                .andExpect(jsonPath("$.name").value("Algoritma CR"));
        getAs(prodiToken, URL + "/" + fisikaInter.getId()).andExpect(status().isOk());
        getAs(prodiToken, URL + "/" + mekanika.getId()).andExpect(status().isNotFound());

        getAs(ntHumToken, URL + "/" + pancasila.getId()).andExpect(status().isOk());
        getAs(ntHumToken, URL + "/" + algoritma.getId()).andExpect(status().isNotFound());
        getAs(superToken, URL + "/nope").andExpect(status().isNotFound())
                .andExpect(jsonPath("$.message").value("Course Not Found"));
    }

    // ---------------------------------------------------------------- create

    @Test
    @DisplayName("POST /course (Super Admin) stores category, sub major and specializations")
    void createBySuperAdmin() throws Exception {
        Map<String, Object> body = body("Basis Data CR", informatika);
        body.put("subMajorId", fsd.getId());
        body.put("specializations", List.of(networking.getId()));

        postAs(superToken, URL, body).andExpect(status().isOk())
                .andExpect(jsonPath("$.category").value("Informatika CR"))
                .andExpect(jsonPath("$.subMajor").value("FSD CR"))
                .andExpect(jsonPath("$.isActive").value(true));

        Course created = courseRepository.findByNameAndDeletedAtIsNull("Basis Data CR").orElseThrow();
        assertThat(created.getCourseSpecializations()).extracting(CourseSpecialization::getSpecializationId)
                .extracting(Specialization::getName).containsExactly("Networking CR");
        assertThat(created.getCreatedBy().getId()).isEqualTo(admin.getId());
    }

    @Test
    @DisplayName("POST /course by a Prodi Admin always lands in their own prodi, whatever categoryId says")
    void createByProdiAdminIsForcedToOwnProdi() throws Exception {
        postAs(prodiToken, URL, body("Jarkom CR", sipil)).andExpect(status().isOk())
                .andExpect(jsonPath("$.category").value("Informatika CR"));
        postAs(prodiToken, URL, body("Jarkom 2 CR", null)).andExpect(status().isOk());
    }

    @Test
    @DisplayName("POST /course by NTHUM is limited to Umum / Entrepreneurship")
    void createByNtHum() throws Exception {
        postAs(ntHumToken, URL, body("Kewarganegaraan CR", umum)).andExpect(status().isOk());
        postAs(ntHumToken, URL, body("Statika CR", sipil)).andExpect(status().isForbidden())
                .andExpect(jsonPath("$.message").value("Category Not Permitted"));
        assertThat(courseRepository.findByNameAndDeletedAtIsNull("Statika CR")).isEmpty();
    }

    @Test
    @DisplayName("POST /course validation: names, numbers, references and required yes/no fields give 400, not 500")
    void createValidation() throws Exception {
        postAs(superToken, URL, body("Algoritma CR", informatika)).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("Name Already Exist"));

        Map<String, Object> noCategory = body("Tanpa Kategori CR", null);
        postAs(superToken, URL, noCategory).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("Category ID Cannot Be NULL"));
        Map<String, Object> unknownCategory = body("Kategori Asing CR", null);
        unknownCategory.put("categoryId", "nope");
        postAs(superToken, URL, unknownCategory).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("Category ID Not Found"));

        Map<String, Object> badSks = body("SKS CR", informatika);
        badSks.put("sksCount", -1);
        postAs(superToken, URL, badSks).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("SKS Count Must Be Between 1 And 4"));
        Map<String, Object> badLecturers = body("Dosen CR", informatika);
        badLecturers.put("lecturerCount", 5);
        postAs(superToken, URL, badLecturers).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("Lecturer Count Must Be Between 1 And 3"));
        Map<String, Object> badCapacity = body("Kapasitas CR", informatika);
        badCapacity.put("capacity", 301);
        postAs(superToken, URL, badCapacity).andExpect(status().isBadRequest());

        Map<String, Object> noIsOdd = body("Ganjil CR", informatika);
        noIsOdd.remove("isOdd");
        postAs(superToken, URL, noIsOdd).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("Is Odd Cannot Be NULL"));

        Map<String, Object> wrongSubMajor = body("SubMajor CR", sipil);
        wrongSubMajor.put("subMajorId", fsd.getId()); // milik Informatika
        postAs(superToken, URL, wrongSubMajor).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("SubMajor Not Found"));

        Map<String, Object> unknownSpec = body("Spesialisasi CR", informatika);
        unknownSpec.put("specializations", List.of("nope"));
        postAs(superToken, URL, unknownSpec).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("Specialization IDs Not Found: nope"));
    }

    @Test
    @DisplayName("POST /course without isLab / isInterdiscipline defaults them to false")
    void createDefaultsOptionalFlags() throws Exception {
        Map<String, Object> body = body("Default CR", informatika);
        body.remove("isLab");
        body.remove("isInterdiscipline");
        postAs(superToken, URL, body).andExpect(status().isOk());
        Course created = courseRepository.findByNameAndDeletedAtIsNull("Default CR").orElseThrow();
        assertThat(created.getIsLab()).isFalse();
        assertThat(created.getIsInterdiscipline()).isFalse();
    }

    // ------------------------------------------------------------------ edit

    @Test
    @DisplayName("PUT /course/{id} updates the course and replaces its specializations")
    void edit() throws Exception {
        data.link(algoritma, networking);
        Specialization ai = data.specialization("AI CR", admin);
        Map<String, Object> body = body("Algoritma Lanjut CR", informatika);
        body.put("sksCount", 4);
        body.put("specializations", List.of(ai.getId()));

        putAs(superToken, URL + "/" + algoritma.getId(), body).andExpect(status().isOk());

        Course reloaded = courseRepository.findById(algoritma.getId()).orElseThrow();
        assertThat(reloaded.getName()).isEqualTo("Algoritma Lanjut CR");
        assertThat(reloaded.getSksCount()).isEqualTo(4);
        assertThat(reloaded.getCourseSpecializations()).extracting(cs -> cs.getSpecializationId().getName())
                .containsExactly("AI CR");
    }

    @Test
    @DisplayName("PUT /course/{id}: Prodi Admin only for own courses, NTHUM only within the fixed categories")
    void editAccess() throws Exception {
        putAs(prodiToken, URL + "/" + algoritma.getId(), body("Algoritma CR", null)).andExpect(status().isOk());
        putAs(prodiToken, URL + "/" + mekanika.getId(), body("Mekanika CR", null)).andExpect(status().isForbidden());
        putAs(prodiToken, URL + "/" + fisikaInter.getId(), body("Fisika CR", null))
                .andExpect(status().isForbidden()); // interdisiplin = boleh dilihat, bukan diubah

        putAs(ntHumToken, URL + "/" + pancasila.getId(), body("Pancasila CR", umum)).andExpect(status().isOk());
        putAs(ntHumToken, URL + "/" + pancasila.getId(), body("Pancasila CR", sipil))
                .andExpect(status().isForbidden()); // tidak boleh memindahkan ke kategori lain
        putAs(superToken, URL + "/" + algoritma.getId(), body("Mekanika CR", informatika))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("Name Already Exist"));
        putAs(superToken, URL + "/nope", body("X CR", informatika)).andExpect(status().isNotFound());
    }

    // -------------------------------------------------------- toggle / delete

    @Test
    @DisplayName("PATCH /course/toggle/{id}/false|true deactivates and reactivates, with the same access rules")
    void toggle() throws Exception {
        patchAs(prodiToken, URL + "/toggle/" + algoritma.getId() + "/false").andExpect(status().isOk())
                .andExpect(jsonPath("$.isActive").value(false));
        assertThat(courseRepository.findById(algoritma.getId()).orElseThrow().getIsActive()).isFalse();

        patchAs(prodiToken, URL + "/toggle/" + algoritma.getId() + "/true").andExpect(status().isOk())
                .andExpect(jsonPath("$.isActive").value(true));
        patchAs(prodiToken, URL + "/toggle/" + mekanika.getId() + "/false").andExpect(status().isForbidden());
        patchAs(superToken, URL + "/toggle/nope/false").andExpect(status().isNotFound());
    }

    @Test
    @DisplayName("DELETE /course/{id} soft deletes; Prodi Admin cannot delete other prodis' courses")
    void delete() throws Exception {
        deleteAs(prodiToken, URL + "/" + mekanika.getId()).andExpect(status().isForbidden());
        deleteAs(prodiToken, URL + "/" + algoritma.getId()).andExpect(status().isOk())
                .andExpect(jsonPath("$.message").value("Course Deleted Successfully"));

        assertThat(courseRepository.findById(algoritma.getId()).orElseThrow().getDeletedAt()).isNotNull();
        getAs(superToken, URL).andExpect(jsonPath("$[*].name", not(hasItem("Algoritma CR"))));
        // Nama boleh dipakai lagi setelah dihapus.
        postAs(superToken, URL, body("Algoritma CR", informatika)).andExpect(status().isOk());
    }

    @Test
    @DisplayName("courses of a deleted category disappear from the course list")
    void coursesOfDeletedCategoryAreHidden() throws Exception {
        deleteAs(superToken, "/api/v1/category/" + sipil.getId()).andExpect(status().isOk());
        getAs(superToken, URL).andExpect(jsonPath("$[*].name", not(hasItem("Mekanika CR"))))
                .andExpect(jsonPath("$[?(@.name in ['Algoritma CR','Pancasila CR'])].name",
                        containsInAnyOrder("Algoritma CR", "Pancasila CR")));
    }
}
