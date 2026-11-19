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
import com.jadwal.restfulapi.model.User;
import com.jadwal.restfulapi.model.enums.Role;
import com.jadwal.restfulapi.repository.CategoryRepository;
import com.jadwal.restfulapi.support.FeatureTestSupport;

/** {@code /api/v1/prodi} (tab Major): hanya Super Admin & BAA; hanya kategori dengan isProdi = true. */
class ProdiControllerFeatureTest extends FeatureTestSupport {

    private static final String URL = "/api/v1/prodi";

    @Autowired private CategoryRepository categoryRepository;

    private User admin;
    private String superToken;
    private String baaToken;
    private String prodiAdminToken;
    private Category informatika;
    private Category wajib;

    @BeforeEach
    void setUp() {
        admin = data.user(Role.SUPERADMIN, "prd-super");
        superToken = data.token(admin);
        baaToken = data.tokenFor(Role.BAA, "prd-baa", null);
        informatika = data.category("Informatika PR", admin);
        prodiAdminToken = data.tokenFor(Role.PRODI, "prd-prodi", informatika);
        wajib = data.category("Wajib PR", false, admin);
    }

    @Test
    @DisplayName("GET /prodi lists only prodis (no plain or fixed categories); other roles are forbidden")
    void listOnlyProdis() throws Exception {
        getAs(baaToken, URL).andExpect(status().isOk())
                .andExpect(jsonPath("$[*].name", hasItem("Informatika PR")))
                .andExpect(jsonPath("$[*].name", not(hasItem("Wajib PR"))))
                .andExpect(jsonPath("$[*].name", not(hasItem("Umum"))));
        getAs(prodiAdminToken, URL).andExpect(status().isForbidden());
        getAs(superToken, URL + "/" + wajib.getId()).andExpect(status().isNotFound());
        getAs(superToken, URL + "/" + informatika.getId()).andExpect(status().isOk())
                .andExpect(jsonPath("$.isProdi").value(true));
    }

    @Test
    @DisplayName("POST / PUT /prodi create and rename prodis; names must be unique across all categories")
    void createAndEdit() throws Exception {
        postAs(superToken, URL, Map.of("name", "Arsitektur PR")).andExpect(status().isOk())
                .andExpect(jsonPath("$.isProdi").value(true));
        postAs(superToken, URL, Map.of("name", "Wajib PR")).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("Name Already Exist"));
        postAs(prodiAdminToken, URL, Map.of("name", "X PR")).andExpect(status().isForbidden());

        putAs(baaToken, URL + "/" + informatika.getId(), Map.of("name", "Teknik Informatika PR"))
                .andExpect(status().isOk());
        Category renamed = categoryRepository.findById(informatika.getId()).orElseThrow();
        assertThat(renamed.getName()).isEqualTo("Teknik Informatika PR");
        assertThat(renamed.getIsProdi()).isTrue();
        putAs(baaToken, URL + "/" + wajib.getId(), Map.of("name", "X PR")).andExpect(status().isNotFound());
        putAs(baaToken, URL + "/" + informatika.getId(), Map.of("name", "Wajib PR")).andExpect(status().isBadRequest());
    }

    @Test
    @DisplayName("DELETE /prodi/{id} soft deletes the prodi, and its Prodi Admin's session stops working")
    void deleteLocksOutProdiAdmin() throws Exception {
        deleteAs(superToken, URL + "/" + informatika.getId()).andExpect(status().isOk())
                .andExpect(jsonPath("$.message").value("Prodi Deleted Successfully"));

        assertThat(categoryRepository.findById(informatika.getId()).orElseThrow().getDeletedAt()).isNotNull();
        getAs(prodiAdminToken, "/api/v1/course").andExpect(status().isUnauthorized());
        deleteAs(superToken, URL + "/" + informatika.getId()).andExpect(status().isNotFound());
    }
}
