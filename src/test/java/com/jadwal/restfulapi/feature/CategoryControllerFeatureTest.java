package com.jadwal.restfulapi.feature;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.everyItem;
import static org.hamcrest.Matchers.in;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.Map;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import com.jadwal.restfulapi.model.Category;
import com.jadwal.restfulapi.model.Lecturer;
import com.jadwal.restfulapi.model.User;
import com.jadwal.restfulapi.model.enums.Role;
import com.jadwal.restfulapi.repository.CategoryRepository;
import com.jadwal.restfulapi.repository.LecturerRepository;
import com.jadwal.restfulapi.support.FeatureTestSupport;
import com.jadwal.restfulapi.util.FixedCategory;

/** {@code /api/v1/category}: daftar publik, baca per role, tulis untuk Super Admin & BAA. */
class CategoryControllerFeatureTest extends FeatureTestSupport {

    private static final String URL = "/api/v1/category";

    @Autowired private CategoryRepository categoryRepository;
    @Autowired private LecturerRepository lecturerRepository;

    private User superAdmin;
    private String superToken;
    private String baaToken;
    private String prodiToken;
    private String ntHumToken;
    private String pmToken;
    private Category informatika;
    private Category wajib;

    @BeforeEach
    void setUp() {
        superAdmin = data.user(Role.SUPERADMIN, "cat-super");
        superToken = data.token(superAdmin);
        baaToken = data.tokenFor(Role.BAA, "cat-baa", null);
        informatika = data.category("Informatika CT", superAdmin);
        prodiToken = data.tokenFor(Role.PRODI, "cat-prodi", informatika);
        ntHumToken = data.tokenFor(Role.NTHUM, "cat-nthum", null);
        pmToken = data.tokenFor(Role.PM, "cat-pm", null);
        wajib = data.category("Wajib CT", false, superAdmin);
    }

    // ------------------------------------------------------------------ read

    @Test
    @DisplayName("GET /category/all is public (used by the timeline tabs)")
    void allIsPublic() throws Exception {
        getAs(null, URL + "/all").andExpect(status().isOk())
                .andExpect(jsonPath("$[?(@.name == 'Wajib CT')]").exists())
                .andExpect(jsonPath("$[?(@.name == 'Informatika CT')]").exists());
    }

    @Test
    @DisplayName("GET /category requires a session and is denied to PM Admin")
    void listAccess() throws Exception {
        getAs(null, URL).andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.message").value("Authentication Failed"));
        getAs(pmToken, URL).andExpect(status().isForbidden());
    }

    @Test
    @DisplayName("GET /category: Super/BAA see everything, Prodi Admin only their prodi, NTHUM only Umum & Entrepreneurship")
    void listIsScopedPerRole() throws Exception {
        getAs(superToken, URL).andExpect(status().isOk())
                .andExpect(jsonPath("$[?(@.id == '" + wajib.getId() + "')]").exists());
        getAs(baaToken, URL).andExpect(jsonPath("$[?(@.id == '" + informatika.getId() + "')]").exists());

        getAs(prodiToken, URL).andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].id").value(informatika.getId()));

        getAs(ntHumToken, URL).andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(2))
                .andExpect(jsonPath("$[*].name", everyItem(in(FixedCategory.NAMES))));
    }

    @Test
    @DisplayName("GET /category/{id} follows the same scoping, 404 for unknown ids")
    void getByIdIsScoped() throws Exception {
        getAs(superToken, URL + "/" + wajib.getId()).andExpect(status().isOk())
                .andExpect(jsonPath("$.isProdi").value(false));
        getAs(prodiToken, URL + "/" + informatika.getId()).andExpect(status().isOk());
        getAs(prodiToken, URL + "/" + wajib.getId()).andExpect(status().isForbidden());
        getAs(ntHumToken, URL + "/" + data.umum().getId()).andExpect(status().isOk());
        getAs(ntHumToken, URL + "/" + wajib.getId()).andExpect(status().isForbidden());
        getAs(superToken, URL + "/does-not-exist").andExpect(status().isNotFound())
                .andExpect(jsonPath("$.message").value("Category Not Found"));
    }

    // ----------------------------------------------------------------- write

    @Test
    @DisplayName("POST /category as Super Admin or BAA creates a non-prodi category")
    void create() throws Exception {
        postAs(superToken, URL, Map.of("name", "Pilihan CT")).andExpect(status().isOk())
                .andExpect(jsonPath("$.name").value("Pilihan CT"))
                .andExpect(jsonPath("$.isProdi").value(false));
        postAs(baaToken, URL, Map.of("name", "Pilihan 2 CT")).andExpect(status().isOk());
    }

    @Test
    @DisplayName("POST /category rejects other roles, duplicate names (including prodi names) and blank names")
    void createValidation() throws Exception {
        postAs(prodiToken, URL, Map.of("name", "Baru CT")).andExpect(status().isForbidden())
                .andExpect(jsonPath("$.message").value("Access Denied"));
        postAs(superToken, URL, Map.of("name", "Wajib CT")).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("Name Already Exist"));
        postAs(superToken, URL, Map.of("name", "Informatika CT")).andExpect(status().isBadRequest());
        postAs(superToken, URL, Map.of("name", "   ")).andExpect(status().isBadRequest());
    }

    @Test
    @DisplayName("PUT /category/{id} renames, and editing a prodi through it keeps it a prodi")
    void editKeepsProdiFlag() throws Exception {
        putAs(superToken, URL + "/" + wajib.getId(), Map.of("name", "Wajib Baru CT")).andExpect(status().isOk());
        assertThat(categoryRepository.findById(wajib.getId()).orElseThrow().getName()).isEqualTo("Wajib Baru CT");

        putAs(superToken, URL + "/" + informatika.getId(), Map.of("name", "Informatika 2 CT")).andExpect(status().isOk());
        Category prodi = categoryRepository.findById(informatika.getId()).orElseThrow();
        assertThat(prodi.getName()).isEqualTo("Informatika 2 CT");
        assertThat(prodi.getIsProdi()).as("prodi must not be demoted to a plain category").isTrue();
        // ...sehingga Prodi Admin-nya tetap bisa memakai token-nya.
        getAs(prodiToken, URL).andExpect(status().isOk());
    }

    @Test
    @DisplayName("PUT /category/{id} rejects names taken by another category and unknown ids")
    void editValidation() throws Exception {
        putAs(superToken, URL + "/" + wajib.getId(), Map.of("name", "Informatika CT"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("Name Already Exist"));
        putAs(superToken, URL + "/nope", Map.of("name", "X")).andExpect(status().isNotFound());
        putAs(ntHumToken, URL + "/" + wajib.getId(), Map.of("name", "X")).andExpect(status().isForbidden());
    }

    @Test
    @DisplayName("DELETE /category/{id} soft deletes the category together with its lecturers")
    void deleteCascadesToLecturers() throws Exception {
        Lecturer lecturer = data.lecturer("Dosen Wajib CT", wajib, superAdmin);

        deleteAs(superToken, URL + "/" + wajib.getId()).andExpect(status().isOk())
                .andExpect(jsonPath("$.message").value("Category Deleted Successfully"));

        getAs(superToken, URL + "/" + wajib.getId()).andExpect(status().isNotFound());
        assertThat(lecturerRepository.findById(lecturer.getId()).orElseThrow().getDeletedAt()).isNotNull();
    }

    @Test
    @DisplayName("DELETE /category/{id} is forbidden for Prodi Admin; fixed categories cannot be deleted or renamed")
    void deleteAccessAndFixedCategories() throws Exception {
        deleteAs(prodiToken, URL + "/" + wajib.getId()).andExpect(status().isForbidden());

        Category umum = data.umum();
        deleteAs(superToken, URL + "/" + umum.getId()).andExpect(status().isBadRequest());
        putAs(superToken, URL + "/" + umum.getId(), Map.of("name", "General")).andExpect(status().isBadRequest());
        putAs(superToken, URL + "/" + umum.getId(), Map.of("name", FixedCategory.UMUM)).andExpect(status().isOk());
        assertThat(categoryRepository.findAllByNameIgnoreCase(FixedCategory.UMUM))
                .filteredOn(c -> c.getDeletedAt() == null).hasSize(1);
    }
}
