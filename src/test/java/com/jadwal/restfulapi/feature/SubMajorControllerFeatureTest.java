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
import com.jadwal.restfulapi.model.SubMajor;
import com.jadwal.restfulapi.model.User;
import com.jadwal.restfulapi.model.enums.Role;
import com.jadwal.restfulapi.repository.CourseRepository;
import com.jadwal.restfulapi.repository.SubMajorRepository;
import com.jadwal.restfulapi.support.FeatureTestSupport;

/**
 * Sub major lewat dua pintu: {@code /api/v1/prodiAdmin/submajor} (Prodi Admin,
 * prodinya sendiri) dan {@code /api/v1/all/submajor/{prodiId}} (Super & BAA).
 */
class SubMajorControllerFeatureTest extends FeatureTestSupport {

    private static final String PRODI_URL = "/api/v1/prodiAdmin/submajor";
    private static final String ALL_URL = "/api/v1/all/submajor";

    @Autowired private SubMajorRepository subMajorRepository;
    @Autowired private CourseRepository courseRepository;

    private User admin;
    private String superToken;
    private String baaToken;
    private String prodiToken;
    private String otherProdiToken;
    private Category informatika;
    private Category sipil;
    private SubMajor fsd;
    private SubMajor struktur;

    @BeforeEach
    void setUp() {
        admin = data.user(Role.SUPERADMIN, "sub-super");
        superToken = data.token(admin);
        baaToken = data.tokenFor(Role.BAA, "sub-baa", null);
        informatika = data.category("Informatika SB", admin);
        sipil = data.category("Sipil SB", admin);
        prodiToken = data.tokenFor(Role.PRODI, "sub-prodi", informatika);
        otherProdiToken = data.tokenFor(Role.PRODI, "sub-prodi2", sipil);
        fsd = data.subMajor("FSD SB", informatika, admin);
        struktur = data.subMajor("Struktur SB", sipil, admin);
    }

    // ------------------------------------------------------------ prodi admin

    @Test
    @DisplayName("Prodi Admin lists and opens only their own prodi's sub majors")
    void prodiAdminReadsOwnOnly() throws Exception {
        getAs(prodiToken, PRODI_URL).andExpect(status().isOk())
                .andExpect(jsonPath("$[*].name", hasItem("FSD SB")))
                .andExpect(jsonPath("$[*].name", not(hasItem("Struktur SB"))));
        getAs(prodiToken, PRODI_URL + "/" + fsd.getId()).andExpect(status().isOk());
        getAs(prodiToken, PRODI_URL + "/" + struktur.getId()).andExpect(status().isNotFound())
                .andExpect(jsonPath("$.message").value("SubMajor Not Found"));
        getAs(superToken, PRODI_URL).andExpect(status().isForbidden());
    }

    @Test
    @DisplayName("Prodi Admin creates, renames and deletes sub majors; names are unique per prodi only")
    void prodiAdminWrites() throws Exception {
        postAs(prodiToken, PRODI_URL, Map.of("name", "Data Science SB")).andExpect(status().isOk());
        postAs(prodiToken, PRODI_URL, Map.of("name", "FSD SB")).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("Name Already Exist"));
        postAs(otherProdiToken, PRODI_URL, Map.of("name", "FSD SB")).andExpect(status().isOk());

        putAs(prodiToken, PRODI_URL + "/" + fsd.getId(), Map.of("name", "Full Stack SB")).andExpect(status().isOk());
        assertThat(subMajorRepository.findById(fsd.getId()).orElseThrow().getName()).isEqualTo("Full Stack SB");
        putAs(prodiToken, PRODI_URL + "/" + struktur.getId(), Map.of("name", "X SB")).andExpect(status().isNotFound());

        deleteAs(otherProdiToken, PRODI_URL + "/" + fsd.getId()).andExpect(status().isNotFound());
        deleteAs(prodiToken, PRODI_URL + "/" + fsd.getId()).andExpect(status().isOk())
                .andExpect(jsonPath("$.message").value("SubMajor Deleted Successfully"));
        assertThat(subMajorRepository.findById(fsd.getId()).orElseThrow().getDeletedAt()).isNotNull();
    }

    @Test
    @DisplayName("deleting a sub major detaches it from its courses instead of deleting them")
    void deleteDetachesCourses() throws Exception {
        Course course = data.course("Kursus SB", 2, false, informatika, admin);
        course.setSubMajorId(fsd);
        courseRepository.save(course);

        deleteAs(prodiToken, PRODI_URL + "/" + fsd.getId()).andExpect(status().isOk());

        Course reloaded = courseRepository.findById(course.getId()).orElseThrow();
        assertThat(reloaded.getSubMajorId()).isNull();
        assertThat(reloaded.getDeletedAt()).isNull();
    }

    // --------------------------------------------------------------- BAA / all

    @Test
    @DisplayName("Super & BAA manage any prodi's sub majors via /all/submajor/{prodiId}")
    void baaManagesAnyProdi() throws Exception {
        getAs(baaToken, ALL_URL + "/" + sipil.getId()).andExpect(status().isOk())
                .andExpect(jsonPath("$[*].name", hasItem("Struktur SB")));
        getAs(baaToken, ALL_URL + "/" + sipil.getId() + "/" + struktur.getId()).andExpect(status().isOk());
        getAs(baaToken, ALL_URL + "/" + sipil.getId() + "/" + fsd.getId()).andExpect(status().isNotFound());

        postAs(superToken, ALL_URL + "/" + sipil.getId(), Map.of("name", "Geoteknik SB")).andExpect(status().isOk());
        postAs(superToken, ALL_URL + "/" + sipil.getId(), Map.of("name", "Struktur SB"))
                .andExpect(status().isBadRequest());
        putAs(baaToken, ALL_URL + "/" + sipil.getId() + "/" + struktur.getId(), Map.of("name", "Struktur 2 SB"))
                .andExpect(status().isOk());
        deleteAs(baaToken, ALL_URL + "/" + sipil.getId() + "/" + struktur.getId()).andExpect(status().isOk());

        Category plain = data.category("Plain SB", false, admin);
        getAs(baaToken, ALL_URL + "/" + plain.getId()).andExpect(status().isForbidden())
                .andExpect(jsonPath("$.message").value("Category Not Prodi"));
        postAs(baaToken, ALL_URL + "/" + plain.getId(), Map.of("name", "X SB")).andExpect(status().isNotFound());
        getAs(prodiToken, ALL_URL + "/" + informatika.getId()).andExpect(status().isForbidden());
    }
}
