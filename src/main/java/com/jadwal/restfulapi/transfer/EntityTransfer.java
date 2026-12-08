package com.jadwal.restfulapi.transfer;

import java.util.List;

import com.jadwal.restfulapi.model.User;

/**
 * Import / export untuk satu tab data. Implementasi didaftarkan sebagai bean dan
 * dipilih oleh DataTransferController berdasarkan {@link #key()}.
 */
public interface EntityTransfer {

    /** Nama di URL: /data/{key}/export. */
    String key();

    /** Nama sheet & awalan nama file. */
    String sheetName();

    List<ColumnSpec> columns();

    boolean canExport(User user);

    List<List<Object>> exportRows(User user);

    /**
     * Baris contoh yang ditulis di baris 2 template & export (urutan sama dengan
     * {@link #columns()}). Baris 2 selalu dilewati saat import. null = tanpa contoh
     * (tab yang hanya bisa di-export).
     */
    default List<Object> exampleRow(User user) {
        return null;
    }

    default boolean supportsImport() {
        return true;
    }

    boolean canImport(User user);

    /** All-or-nothing: bila ada baris bermasalah, tidak ada yang disimpan. */
    ImportResult importRows(User user, TabularData data);
}
