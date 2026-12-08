package com.jadwal.restfulapi.transfer;

import java.util.Locale;
import java.util.Map;

/**
 * Satu baris data dari file import. {@code rowNumber} adalah nomor baris seperti
 * yang terlihat di Excel (header = baris 1), dipakai di pesan error.
 */
public record TabularRow(int rowNumber, Map<String, String> cells) {

    public static String normalizeHeader(String header) {
        return header == null ? "" : header.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9]", "");
    }

    /** Nilai sel (sudah di-trim), atau null bila kosong / kolomnya tidak ada. */
    public String get(String column) {
        String value = cells.get(normalizeHeader(column));
        if (value == null)
            return null;
        String trimmed = TransferValues.clean(value);
        return trimmed.isEmpty() ? null : trimmed;
    }

    public boolean isBlank() {
        return cells.values().stream().allMatch(v -> v == null || TransferValues.clean(v).isEmpty());
    }
}
