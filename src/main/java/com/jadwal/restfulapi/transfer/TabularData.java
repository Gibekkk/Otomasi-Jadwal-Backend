package com.jadwal.restfulapi.transfer;

import java.util.List;
import java.util.Set;

/**
 * Isi file import: kunci header (ternormalisasi) + baris-baris data yang tidak kosong.
 * Baris data pertama (baris contoh, biasanya baris 2) TIDAK termasuk di {@code rows};
 * nomornya ada di {@code exampleRowNumber} (null bila file tidak punya baris data sama sekali).
 */
public record TabularData(Set<String> headerKeys, List<TabularRow> rows, Integer exampleRowNumber) {

    public TabularData(Set<String> headerKeys, List<TabularRow> rows) {
        this(headerKeys, rows, null);
    }

    /** Apakah kolom ada di header file. Kolom yang tidak ada = nilai lama dipertahankan. */
    public boolean hasColumn(String column) {
        return headerKeys.contains(TabularRow.normalizeHeader(column));
    }
}
