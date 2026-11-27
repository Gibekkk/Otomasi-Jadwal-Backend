package com.jadwal.restfulapi.seeder;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.LocalDateTime;
import java.util.List;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;

import com.jadwal.restfulapi.model.AcademicPeriod;
import com.jadwal.restfulapi.model.Category;
import com.jadwal.restfulapi.model.TimelineGeneration;
import com.jadwal.restfulapi.model.User;
import com.jadwal.restfulapi.model.enums.Role;
import com.jadwal.restfulapi.repository.AcademicPeriodRepository;
import com.jadwal.restfulapi.repository.CategoryRepository;
import com.jadwal.restfulapi.repository.TimelineGenerationRepository;
import com.jadwal.restfulapi.repository.UserRepository;
import com.jadwal.restfulapi.support.TestData;
import com.jadwal.restfulapi.util.FixedCategory;
import com.jadwal.restfulapi.util.PasswordHasherMatcher;

/**
 * DataSeeder: Super Admin pertama + kategori tetap (Entrepreneurship, Umum).
 * Seeder sudah jalan sekali saat context start; test memanggilnya lagi untuk
 * membuktikan seeder aman dijalankan berulang (tiap restart aplikasi).
 */
@SpringBootTest
@AutoConfigureMockMvc
@Transactional
class DataSeederTest {

    @Autowired private DataSeeder dataSeeder;
    @Autowired private UserRepository userRepository;
    @Autowired private CategoryRepository categoryRepository;
    @Autowired private TestData data;
    @Autowired private PasswordHasherMatcher passwordHasherMatcher;
    @Autowired private MockMvc mockMvc;
    @Autowired private AcademicPeriodRepository academicPeriodRepository;
    @Autowired private TimelineGenerationRepository timelineGenerationRepository;

    @Test
    @DisplayName("with no academic periods yet, the seeder registers each year/semester used by past generations once")
    void seedsAcademicPeriodsFromHistoryOnce() {
        assertThat(academicPeriodRepository.count()).isZero();
        User admin = userRepository.findByUsernameAndDeletedAtIsNull("superadmin").orElseThrow();
        generation(2025, true, admin);
        generation(2025, true, admin);
        generation(2025, false, admin);

        dataSeeder.run();

        List<AcademicPeriod> periods = academicPeriodRepository.findAllByDeletedAtIsNull();
        assertThat(periods).extracting(AcademicPeriod::getLabel)
                .containsExactlyInAnyOrder("2025/2026 Odd", "2025/2026 Even");

        // Sekali saja: periode yang dihapus admin tidak dibuat lagi saat restart.
        AcademicPeriod removed = periods.get(0);
        removed.setDeletedAt(LocalDateTime.now());
        academicPeriodRepository.save(removed);
        dataSeeder.run();
        assertThat(academicPeriodRepository.findAllByDeletedAtIsNull()).hasSize(1);
        assertThat(academicPeriodRepository.count()).isEqualTo(2);
    }

    private void generation(int year, boolean isOdd, User by) {
        TimelineGeneration generation = new TimelineGeneration();
        generation.setAcademicYear(year);
        generation.setIsOdd(isOdd);
        generation.setGeneratedBy(by);
        timelineGenerationRepository.save(generation);
    }

    @Test
    @DisplayName("startup seeds a Super Admin 'superadmin' with the temporary password 'superadmin'")
    void seedsSuperAdmin() {
        User superAdmin = userRepository.findByUsernameAndDeletedAtIsNull("superadmin").orElseThrow();
        assertThat(superAdmin.getRole()).isEqualTo(Role.SUPERADMIN);
        assertThat(passwordHasherMatcher.matchPassword("superadmin", superAdmin.getPassword())).isTrue();
    }

    @Test
    @DisplayName("re-running the seeder never resets a Super Admin password that was already changed")
    void doesNotResetChangedPassword() {
        User superAdmin = userRepository.findByUsernameAndDeletedAtIsNull("superadmin").orElseThrow();
        superAdmin.setPassword(passwordHasherMatcher.hashPassword("a-new-strong-password"));
        userRepository.save(superAdmin);

        dataSeeder.run();

        User reloaded = userRepository.findById(superAdmin.getId()).orElseThrow();
        assertThat(passwordHasherMatcher.matchPassword("a-new-strong-password", reloaded.getPassword())).isTrue();
        assertThat(userRepository.findAllByDeletedAtIsNull().stream()
                .filter(u -> u.getRole() == Role.SUPERADMIN).count()).isEqualTo(1);
    }

    @Test
    @DisplayName("startup seeds Entrepreneurship and Umum as active, non-prodi categories")
    void seedsFixedCategories() {
        for (String name : FixedCategory.NAMES) {
            List<Category> matches = activeByName(name);
            assertThat(matches).as(name).hasSize(1);
            assertThat(matches.get(0).getIsProdi()).as(name).isFalse();
        }
    }

    @Test
    @DisplayName("seeder restores a deleted fixed category and forces it back to non-prodi, without duplicating")
    void restoresDeletedOrProdiFixedCategory() {
        Category umum = activeByName(FixedCategory.UMUM).get(0);
        umum.setDeletedAt(LocalDateTime.now());
        umum.setIsProdi(true);
        categoryRepository.save(umum);

        dataSeeder.run();

        Category reloaded = categoryRepository.findById(umum.getId()).orElseThrow();
        assertThat(reloaded.getDeletedAt()).isNull();
        assertThat(reloaded.getIsProdi()).isFalse();
        assertThat(categoryRepository.findAllByNameIgnoreCase(FixedCategory.UMUM)).hasSize(1);
    }

    @Test
    @DisplayName("seeder renames the legacy misspelling 'Enterpreneurship' instead of creating a duplicate")
    void renamesLegacyMisspelling() {
        Category current = activeByName(FixedCategory.ENTREPRENEURSHIP).get(0);
        current.setName("Enterpreneurship");
        categoryRepository.save(current);

        dataSeeder.run();

        assertThat(categoryRepository.findById(current.getId()).orElseThrow().getName())
                .isEqualTo(FixedCategory.ENTREPRENEURSHIP);
        assertThat(categoryRepository.findAllByNameIgnoreCase(FixedCategory.ENTREPRENEURSHIP)).hasSize(1);
        assertThat(categoryRepository.findAllByNameIgnoreCase("Enterpreneurship")).isEmpty();
    }

    @Test
    @DisplayName("fixed categories cannot be deleted or renamed through the API")
    void fixedCategoriesAreProtected() throws Exception {
        String token = superAdminToken();
        Category entrepreneurship = activeByName(FixedCategory.ENTREPRENEURSHIP).get(0);

        mockMvc.perform(delete("/api/v1/category/" + entrepreneurship.getId()).header("Token", token))
                .andExpect(status().isBadRequest());
        mockMvc.perform(put("/api/v1/category/" + entrepreneurship.getId()).header("Token", token)
                .contentType(MediaType.APPLICATION_JSON).content("{\"name\":\"Kewirausahaan\"}"))
                .andExpect(status().isBadRequest());

        Category reloaded = categoryRepository.findById(entrepreneurship.getId()).orElseThrow();
        assertThat(reloaded.getName()).isEqualTo(FixedCategory.ENTREPRENEURSHIP);
        assertThat(reloaded.getDeletedAt()).isNull();
    }

    private List<Category> activeByName(String name) {
        return categoryRepository.findAllByNameIgnoreCase(name).stream()
                .filter(c -> c.getDeletedAt() == null).toList();
    }

    private String superAdminToken() {
        return data.token(userRepository.findByUsernameAndDeletedAtIsNull("superadmin").orElseThrow());
    }
}
