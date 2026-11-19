package com.jadwal.restfulapi.transfer;

import java.util.List;
import java.util.Set;

/** Isi file import: kunci header (ternormalisasi) + baris-baris data yang tidak kosong. */
public record TabularData(Set<String> headerKeys, List<TabularRow> rows) {

    /** Apakah kolom ada di header file. Kolom yang tidak ada = nilai lama dipertahankan. */
    public boolean hasColumn(String column) {
        return headerKeys.contains(TabularRow.normalizeHeader(column));
    }
}
