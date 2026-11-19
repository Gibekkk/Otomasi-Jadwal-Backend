package com.jadwal.restfulapi.util;

import java.util.List;
import java.util.Map;

import com.jadwal.restfulapi.model.Category;

/**
 * Kategori non-prodi yang wajib selalu ada. Banyak pengecekan akses (mis.
 * NTHUM Admin) mencocokkan kategori berdasarkan NAMA ini persis, jadi
 * kategori ini di-seed saat startup dan tidak boleh di-rename / dihapus
 * lewat API.
 */
public final class FixedCategory {

    public static final String ENTREPRENEURSHIP = "Entrepreneurship";
    public static final String UMUM = "Umum";

    public static final List<String> NAMES = List.of(ENTREPRENEURSHIP, UMUM);

    /**
     * Ejaan lama yang pernah dipakai di database -> nama baku. Seeder
     * mengganti nama baris lama ini (id & relasinya tetap), alih-alih
     * membuat kategori duplikat.
     */
    public static final Map<String, String> LEGACY_NAMES = Map.of("Enterpreneurship", ENTREPRENEURSHIP);

    private FixedCategory() {
    }

    public static boolean isFixed(Category category) {
        return category != null && NAMES.contains(category.getName());
    }
}
