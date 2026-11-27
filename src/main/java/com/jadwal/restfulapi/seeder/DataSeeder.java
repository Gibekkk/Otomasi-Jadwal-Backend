package com.jadwal.restfulapi.seeder;

import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

import org.springframework.boot.CommandLineRunner;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;

import com.jadwal.restfulapi.model.AcademicPeriod;
import com.jadwal.restfulapi.model.Category;
import com.jadwal.restfulapi.model.FreeTable;
import com.jadwal.restfulapi.model.Schedule;
import com.jadwal.restfulapi.model.User;
import com.jadwal.restfulapi.model.enums.Role;
import com.jadwal.restfulapi.repository.AcademicPeriodRepository;
import com.jadwal.restfulapi.repository.CategoryRepository;
import com.jadwal.restfulapi.repository.FreeTableRepository;
import com.jadwal.restfulapi.repository.ScheduleRepository;
import com.jadwal.restfulapi.repository.TimelineGenerationRepository;
import com.jadwal.restfulapi.repository.UserRepository;
import com.jadwal.restfulapi.util.FixedCategory;
import com.jadwal.restfulapi.util.PasswordHasherMatcher;

import lombok.RequiredArgsConstructor;

@Component
@Order(1)
@RequiredArgsConstructor
public class DataSeeder implements CommandLineRunner {

    private final ScheduleRepository scheduleRepository;
    private final FreeTableRepository freeTableRepository;
    private final UserRepository userRepository;
    private final CategoryRepository categoryRepository;
    private final PasswordHasherMatcher passwordHasherMatcher;
    private final AcademicPeriodRepository academicPeriodRepository;
    private final TimelineGenerationRepository timelineGenerationRepository;

    private static final LocalTime SCHEDULE_START = LocalTime.of(7, 30);
    private static final LocalTime SCHEDULE_END = LocalTime.of(16, 40);
    private static final int SCHEDULE_INTERVAL_MINUTES = 50;

    private static final boolean FREE_TABLE_IS_GENERATING = false;

    // Akun Super Admin pertama. Password ini SEMENTARA -- wajib diganti
    // setelah login pertama (PUT /api/v1/user/{id}).
    static final String SUPERADMIN_USERNAME = "superadmin";
    static final String SUPERADMIN_TEMPORARY_PASSWORD = "superadmin";
    private static final String SUPERADMIN_NAME = "Super Admin";

    @Override
    public void run(String... args) {
        seedSchedules();
        seedFreeTable();
        User superAdmin = seedSuperAdmin();
        seedFixedCategories(superAdmin);
        seedAcademicPeriodsFromHistory(superAdmin);
    }

    private void seedSchedules() {
        List<LocalTime[]> slots = buildScheduleSlots();
        int inserted = 0;
        for (LocalTime[] slot : slots) {
            if (!scheduleRepository.existsByTimeStart(slot[0])) {
                Schedule schedule = new Schedule();
                schedule.setTimeStart(slot[0]);
                schedule.setTimeEnd(slot[1]);
                scheduleRepository.save(schedule);
                inserted++;
            }
        }
        if (inserted > 0) {
            System.out.println("Schedule seeder: " + inserted + " slot ditambahkan.");
        }
    }

    private List<LocalTime[]> buildScheduleSlots() {
        List<LocalTime[]> slots = new ArrayList<>();
        LocalTime current = SCHEDULE_START;
        while (current.isBefore(SCHEDULE_END)) {
            LocalTime next = current.plusMinutes(SCHEDULE_INTERVAL_MINUTES);
            if (next.isAfter(SCHEDULE_END)) {
                next = SCHEDULE_END;
            }
            slots.add(new LocalTime[] { current, next });
            current = next;
        }
        return slots;
    }

    private void seedFreeTable() {
        boolean exists = freeTableRepository
                .findFirstByOrderByIdAsc()
                .isPresent();
        if (!exists) {
            FreeTable freeTable = new FreeTable();
            freeTable.setIsGenerating(FREE_TABLE_IS_GENERATING);
            freeTableRepository.save(freeTable);
            System.out.println("FreeTable seeder: data ditambahkan.");
        }
    }

    /**
     * Buat akun Super Admin pertama, HANYA kalau belum ada satu pun Super
     * Admin aktif. Akun yang sudah ada tidak pernah disentuh -- password
     * yang sudah diganti tidak akan direset ke password sementara saat
     * restart.
     *
     * @return Super Admin aktif (yang sudah ada atau yang baru dibuat), atau
     *         null kalau tidak bisa dibuat
     */
    private User seedSuperAdmin() {
        Optional<User> existing = userRepository.findFirstByRoleAndDeletedAtIsNull(Role.SUPERADMIN);
        if (existing.isPresent())
            return existing.get();

        if (userRepository.findByUsername(SUPERADMIN_USERNAME).isPresent()) {
            System.err.println("SuperAdmin seeder: username '" + SUPERADMIN_USERNAME
                    + "' sudah dipakai akun lain (non-aktif / role berbeda), Super Admin TIDAK dibuat.");
            return null;
        }

        User superAdmin = new User();
        superAdmin.setUsername(SUPERADMIN_USERNAME);
        superAdmin.setPassword(passwordHasherMatcher.hashPassword(SUPERADMIN_TEMPORARY_PASSWORD));
        superAdmin.setName(SUPERADMIN_NAME);
        superAdmin.setRole(Role.SUPERADMIN);
        superAdmin.setCreatedAt(LocalDateTime.now());
        superAdmin.setUpdatedAt(LocalDateTime.now());
        superAdmin = userRepository.save(superAdmin);
        System.out.println("SuperAdmin seeder: akun '" + SUPERADMIN_USERNAME
                + "' dibuat dengan password SEMENTARA -- SEGERA ganti password setelah login pertama!");
        return superAdmin;
    }

    /**
     * Sekali saja, saat tabel academic_periods masih benar-benar kosong (termasuk
     * yang terhapus): daftarkan pasangan tahun ajaran + semester yang sudah
     * pernah dipakai generate, supaya dropdown Generate Timeline tidak kosong
     * setelah fitur ini pertama kali di-deploy. Setelah itu periode hanya
     * dikelola lewat tab Academic Year, dan periode yang dihapus tidak muncul lagi.
     */
    private void seedAcademicPeriodsFromHistory(User creator) {
        if (creator == null || academicPeriodRepository.count() > 0)
            return;
        Set<String> seen = new LinkedHashSet<>();
        int inserted = 0;
        for (var generation : timelineGenerationRepository.findAll()) {
            int year = generation.getAcademicYear();
            Boolean isOdd = generation.getIsOdd();
            if (isOdd == null || year < 2000 || year > 2100 || !seen.add(year + "-" + isOdd))
                continue;
            AcademicPeriod period = new AcademicPeriod();
            period.setAcademicYear(year);
            period.setIsOdd(isOdd);
            period.setCreatedBy(creator);
            period.setEditedBy(creator);
            period.setCreatedAt(LocalDateTime.now());
            period.setUpdatedAt(LocalDateTime.now());
            academicPeriodRepository.save(period);
            inserted++;
        }
        if (inserted > 0)
            System.out.println("AcademicPeriod seeder: " + inserted + " periode dari riwayat generate ditambahkan.");
    }

    /**
     * Pastikan kategori tetap (Entrepreneurship, Umum) ada, aktif, dan bukan
     * prodi. Baris yang sudah ada dipakai ulang (termasuk yang namanya salah
     * eja / beda huruf besar-kecil, atau yang sempat dihapus) supaya course
     * & dosen yang sudah terhubung tetap terhubung.
     */
    private void seedFixedCategories(User creator) {
        for (String name : FixedCategory.NAMES) {
            Optional<Category> existing = findFixedCategoryCandidate(name);
            if (existing.isPresent()) {
                normalizeFixedCategory(existing.get(), name);
            } else if (creator != null) {
                Category category = new Category();
                category.setName(name);
                category.setIsProdi(false);
                category.setCreatedBy(creator);
                category.setEditedBy(creator);
                category.setCreatedAt(LocalDateTime.now());
                category.setUpdatedAt(LocalDateTime.now());
                categoryRepository.save(category);
                System.out.println("Category seeder: kategori '" + name + "' ditambahkan.");
            } else {
                System.err.println("Category seeder: kategori '" + name
                        + "' tidak bisa dibuat karena tidak ada Super Admin aktif sebagai pembuatnya.");
            }
        }
    }

    private Optional<Category> findFixedCategoryCandidate(String name) {
        List<Category> candidates = new ArrayList<>(categoryRepository.findAllByNameIgnoreCase(name));
        for (Map.Entry<String, String> legacy : FixedCategory.LEGACY_NAMES.entrySet()) {
            if (legacy.getValue().equals(name))
                candidates.addAll(categoryRepository.findAllByNameIgnoreCase(legacy.getKey()));
        }
        // Prioritas: nama persis & aktif, lalu aktif apa pun, lalu yang terhapus.
        return candidates.stream()
                .min(Comparator.comparing((Category c) -> c.getDeletedAt() != null)
                        .thenComparing(c -> !c.getName().equals(name)));
    }

    private void normalizeFixedCategory(Category category, String name) {
        boolean changed = false;
        if (!name.equals(category.getName())) {
            System.out.println("Category seeder: kategori '" + category.getName() + "' diganti nama menjadi '"
                    + name + "'.");
            category.setName(name);
            changed = true;
        }
        if (!Boolean.FALSE.equals(category.getIsProdi())) {
            category.setIsProdi(false);
            changed = true;
        }
        if (category.getDeletedAt() != null) {
            category.setDeletedAt(null);
            changed = true;
        }
        if (changed) {
            category.setUpdatedAt(LocalDateTime.now());
            categoryRepository.save(category);
            System.out.println("Category seeder: kategori '" + name + "' dipulihkan / dinormalisasi.");
        }
    }
}
