package com.jadwal.restfulapi.transfer;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

import org.springframework.beans.factory.annotation.Autowired;

import com.jadwal.restfulapi.model.Category;
import com.jadwal.restfulapi.model.Specialization;
import com.jadwal.restfulapi.model.User;
import com.jadwal.restfulapi.service.AuthService;
import com.jadwal.restfulapi.service.CategoryService;
import com.jadwal.restfulapi.service.SpecializationService;
import com.jadwal.restfulapi.util.FixedCategory;

/**
 * Kerangka import dua tahap: (1) setiap baris divalidasi dan diubah menjadi
 * {@link Plan} tanpa menyentuh database, (2) bila tidak ada error sama sekali,
 * semua plan dijalankan. Implementasi memanggil {@link #execute} dari method
 * {@code @Transactional}, jadi kegagalan di tahap 2 juga membatalkan semuanya.
 */
public abstract class AbstractEntityTransfer implements EntityTransfer {

    @Autowired
    protected AuthService authService;

    @Autowired
    protected CategoryService categoryService;

    @Autowired
    protected SpecializationService specializationService;

    protected enum Kind {
        CREATE, UPDATE, SKIP
    }

    protected record Plan(Kind kind, Runnable action, String skipReason) {
        public static Plan create(Runnable action) {
            return new Plan(Kind.CREATE, action, null);
        }

        public static Plan update(Runnable action) {
            return new Plan(Kind.UPDATE, action, null);
        }

        public static Plan skip(String reason) {
            return new Plan(Kind.SKIP, null, reason);
        }
    }

    protected ImportResult execute(TabularData data, List<String> requiredColumns,
            Function<TabularRow, Plan> planner) {
        List<RowError> errors = new ArrayList<>();
        for (String column : requiredColumns) {
            if (!data.hasColumn(column))
                errors.add(new RowError(0, "Missing Column \"" + column + "\""));
        }
        if (!errors.isEmpty())
            throw new ImportValidationException(errors);
        if (data.rows().isEmpty())
            throw new ImportValidationException(List.of(new RowError(0,
                    "File Has No Data Rows (Row 2 Is The Example Row And Is Never Imported, Start Your Data At Row 3)")));

        List<Map.Entry<TabularRow, Plan>> plans = new ArrayList<>();
        for (TabularRow row : data.rows()) {
            try {
                plans.add(Map.entry(row, planner.apply(row)));
            } catch (IllegalArgumentException e) {
                errors.add(new RowError(row.rowNumber(), e.getMessage()));
            }
        }
        if (!errors.isEmpty())
            throw new ImportValidationException(errors);

        int created = 0;
        int updated = 0;
        List<RowError> skipped = new ArrayList<>();
        for (Map.Entry<TabularRow, Plan> entry : plans) {
            Plan plan = entry.getValue();
            if (plan.kind() == Kind.SKIP) {
                skipped.add(new RowError(entry.getKey().rowNumber(), plan.skipReason()));
                continue;
            }
            try {
                plan.action().run();
            } catch (IllegalArgumentException | IllegalStateException e) {
                // RuntimeException -> transaksi di-rollback oleh pemanggil @Transactional.
                throw new ImportValidationException(
                        List.of(new RowError(entry.getKey().rowNumber(), e.getMessage())));
            }
            if (plan.kind() == Kind.CREATE)
                created++;
            else
                updated++;
        }
        return new ImportResult(created, updated, skipped);
    }

    // ------------------------------------------------------------ role helpers

    protected boolean isSuper(User user) {
        return authService.isSuperAdmin(user);
    }

    protected boolean isBaa(User user) {
        return authService.isBaaAdmin(user);
    }

    protected boolean isPm(User user) {
        return authService.isPmAdmin(user);
    }

    protected boolean isProdi(User user) {
        return authService.isProdiAdmin(user);
    }

    protected boolean isNtHum(User user) {
        return authService.isNtHumAdmin(user);
    }

    /**
     * Kategori yang boleh disentuh user, sama dengan aturan endpoint POST/PUT:
     * Prodi Admin hanya prodinya sendiri, NTHUM Admin hanya Umum / Entrepreneurship.
     */
    protected boolean canManageCategory(User user, Category category) {
        if (category == null)
            return false;
        if (isProdi(user))
            return user.getProdiId() != null && user.getProdiId().getId().equals(category.getId());
        if (isNtHum(user))
            return FixedCategory.isFixed(category);
        return true;
    }

    /** Kategori di baris contoh: prodi sendiri untuk Prodi Admin, Umum untuk NTHUM Admin. */
    protected String exampleCategory(User user) {
        if (isProdi(user) && user.getProdiId() != null)
            return user.getProdiId().getName();
        if (isNtHum(user))
            return "Umum";
        return "Informatics";
    }

    // --------------------------------------------------------- lookup helpers

    /** Lookup kategori aktif berdasarkan nama (case-insensitive). */
    protected Map<String, Category> categoriesByName() {
        return categoryService.findAllCategory().stream()
                .collect(Collectors.toMap(c -> TransferValues.norm(c.getName()), c -> c, (a, b) -> a));
    }

    protected Category resolveCategory(Map<String, Category> categories, String name) {
        Category category = categories.get(TransferValues.norm(name));
        if (category == null)
            throw new IllegalArgumentException("Category \"" + name + "\" Not Found");
        return category;
    }

    protected Map<String, Specialization> specializationsByName() {
        return specializationService.findAllSpecialization().stream()
                .collect(Collectors.toMap(s -> TransferValues.norm(s.getName()), s -> s, (a, b) -> a));
    }

    /** Nama-nama spesialisasi dalam satu sel -> daftar ID; error menyebut nama yang tidak dikenal. */
    protected List<String> resolveSpecializationIds(Map<String, Specialization> specializations, String cell) {
        List<String> ids = new ArrayList<>();
        List<String> unknown = new ArrayList<>();
        for (String name : TransferValues.splitList(cell)) {
            Specialization specialization = specializations.get(TransferValues.norm(name));
            if (specialization == null)
                unknown.add(name);
            else if (!ids.contains(specialization.getId()))
                ids.add(specialization.getId());
        }
        if (!unknown.isEmpty())
            throw new IllegalArgumentException("Specialization Not Found: " + String.join(", ", unknown)
                    + TransferValues.commaHint(unknown));
        return ids;
    }

    protected static String requireName(TabularRow row, int maxLength) {
        String name = row.get("Name");
        if (name == null)
            throw new IllegalArgumentException("Name Cannot Be Empty");
        if (name.length() > maxLength)
            throw new IllegalArgumentException("Name Exceeded Max Length (" + maxLength + ")");
        return name;
    }
}
