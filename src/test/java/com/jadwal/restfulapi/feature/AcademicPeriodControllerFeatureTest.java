package com.jadwal.restfulapi.feature;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.Map;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import com.jadwal.restfulapi.model.AcademicPeriod;
import com.jadwal.restfulapi.model.User;
import com.jadwal.restfulapi.model.enums.Role;
import com.jadwal.restfulapi.repository.AcademicPeriodRepository;
import com.jadwal.restfulapi.support.FeatureTestSupport;

/**
 * {@code /api/v1/academicPeriod}: tulis untuk Super Admin & BAA, baca untuk semua
 * role yang boleh generate (Super Admin, BAA, Prodi Admin) karena dropdown
 * Generate Timeline diisi dari sini.
 */
class AcademicPeriodControllerFeatureTest extends FeatureTestSupport {

    private static final String URL = "/api/v1/academicPeriod";

    @Autowired private AcademicPeriodRepository academicPeriodRepository;

    private User baa;
    private String superToken;
    private String baaToken;
    private String prodiToken;
    private String pmToken;
    private String nthumToken;
    private AcademicPeriod existing;

    @BeforeEach
    void setUp() {
        superToken = data.tokenFor(Role.SUPERADMIN, "ap-super", null);
        baa = data.user(Role.BAA, "ap-baa");
        baaToken = data.token(baa);
        prodiToken = data.tokenFor(Role.PRODI, "ap-prodi", data.category("AP Prodi", baa));
        pmToken = data.tokenFor(Role.PM, "ap-pm", null);
        nthumToken = data.tokenFor(Role.NTHUM, "ap-nthum", null);
        existing = data.academicPeriod(2026, true, baa);
    }

    // ------------------------------------------------------------------ read

    @Test
    @DisplayName("GET list needs a session, and is readable by Super, BAA and Prodi Admin only")
    void listRoles() throws Exception {
        getAs(null, URL).andExpect(status().isUnauthorized());
        for (String token : new String[] { superToken, baaToken, prodiToken })
            getAs(token, URL).andExpect(status().isOk())
                    .andExpect(jsonPath("$[?(@.id == '" + existing.getId() + "')].label").value("2026/2027 Odd"));
        getAs(pmToken, URL).andExpect(status().isForbidden());
        getAs(nthumToken, URL).andExpect(status().isForbidden());
    }

    @Test
    @DisplayName("GET list is newest first: higher year first, and Even before Odd within a year")
    void listOrder() throws Exception {
        data.academicPeriod(2025, true, baa);
        data.academicPeriod(2026, false, baa);
        data.academicPeriod(2025, false, baa);
        getAs(baaToken, URL).andExpect(status().isOk())
                .andExpect(jsonPath("$[0].label").value("2026/2027 Even"))
                .andExpect(jsonPath("$[1].label").value("2026/2027 Odd"))
                .andExpect(jsonPath("$[2].label").value("2025/2026 Even"))
                .andExpect(jsonPath("$[3].label").value("2025/2026 Odd"));
    }

    @Test
    @DisplayName("GET by id returns the period with semester + label, or 404")
    void getById() throws Exception {
        getAs(prodiToken, URL + "/" + existing.getId()).andExpect(status().isOk())
                .andExpect(jsonPath("$.academicYear").value(2026))
                .andExpect(jsonPath("$.isOdd").value(true))
                .andExpect(jsonPath("$.semester").value("Odd"));
        getAs(baaToken, URL + "/nope").andExpect(status().isNotFound())
                .andExpect(jsonPath("$.message").value("Academic Period Not Found"));
    }

    // ---------------------------------------------------------------- write

    @Test
    @DisplayName("POST as BAA or Super creates a period; other roles are 403")
    void createRoles() throws Exception {
        postAs(baaToken, URL, Map.of("academicYear", 2027, "isOdd", true)).andExpect(status().isOk())
                .andExpect(jsonPath("$.label").value("2027/2028 Odd"));
        postAs(superToken, URL, Map.of("academicYear", 2027, "isOdd", false)).andExpect(status().isOk())
                .andExpect(jsonPath("$.semester").value("Even"));
        for (String token : new String[] { prodiToken, pmToken, nthumToken })
            postAs(token, URL, Map.of("academicYear", 2030, "isOdd", true)).andExpect(status().isForbidden());
        assertThat(academicPeriodRepository.findAllByDeletedAtIsNull()).hasSize(3);
    }

    @Test
    @DisplayName("POST validates year range, required fields and duplicates")
    void createValidation() throws Exception {
        postAs(baaToken, URL, Map.of("isOdd", true)).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("Academic Year Cannot Be NULL"));
        postAs(baaToken, URL, Map.of("academicYear", 1999, "isOdd", true)).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("Academic Year Must Be Between 2000 And 2100"));
        postAs(baaToken, URL, Map.of("academicYear", 2027)).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("Is Odd Cannot Be NULL"));
        postAs(baaToken, URL, Map.of("academicYear", 2026, "isOdd", true)).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("Academic Period Already Exist"));
    }

    @Test
    @DisplayName("a deleted period can be created again")
    void recreateAfterDelete() throws Exception {
        deleteAs(baaToken, URL + "/" + existing.getId()).andExpect(status().isOk());
        postAs(baaToken, URL, Map.of("academicYear", 2026, "isOdd", true)).andExpect(status().isOk());
    }

    @Test
    @DisplayName("PUT edits the period, rejects a duplicate of another period, allows re-saving itself")
    void edit() throws Exception {
        AcademicPeriod other = data.academicPeriod(2026, false, baa);
        putAs(baaToken, URL + "/" + existing.getId(), Map.of("academicYear", 2026, "isOdd", true))
                .andExpect(status().isOk());
        putAs(baaToken, URL + "/" + existing.getId(), Map.of("academicYear", 2026, "isOdd", false))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("Academic Period Already Exist"));
        putAs(superToken, URL + "/" + other.getId(), Map.of("academicYear", 2028, "isOdd", false))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.label").value("2028/2029 Even"));
        putAs(prodiToken, URL + "/" + other.getId(), Map.of("academicYear", 2029, "isOdd", false))
                .andExpect(status().isForbidden());
        putAs(baaToken, URL + "/nope", Map.of("academicYear", 2029, "isOdd", false))
                .andExpect(status().isNotFound());
    }

    @Test
    @DisplayName("DELETE soft-deletes (gone from list and by-id); Prodi Admin is 403")
    void delete() throws Exception {
        deleteAs(prodiToken, URL + "/" + existing.getId()).andExpect(status().isForbidden());
        deleteAs(baaToken, URL + "/" + existing.getId()).andExpect(status().isOk())
                .andExpect(jsonPath("$.message").value("Academic Period Deleted Successfully"));
        assertThat(academicPeriodRepository.findById(existing.getId()).orElseThrow().getDeletedAt()).isNotNull();
        getAs(baaToken, URL + "/" + existing.getId()).andExpect(status().isNotFound());
        deleteAs(baaToken, URL + "/" + existing.getId()).andExpect(status().isNotFound());
    }

    @Test
    @DisplayName("writes are blocked while a timeline is generating, reads are not")
    void blockedWhileGenerating() throws Exception {
        data.setGenerating(true);
        postAs(baaToken, URL, Map.of("academicYear", 2031, "isOdd", true)).andExpect(status().isConflict());
        getAs(baaToken, URL).andExpect(status().isOk());
    }
}
