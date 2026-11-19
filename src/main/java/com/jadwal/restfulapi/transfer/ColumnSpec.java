package com.jadwal.restfulapi.transfer;

/**
 * Satu kolom file import/export. {@code guide} ditulis ke sheet "Guide" pada
 * template XLSX supaya admin tahu format isinya.
 */
public record ColumnSpec(String name, String guide) {

    /** Kunci pencocokan header: huruf kecil tanpa spasi/simbol ("Lab Type" == "lab_type" == "labtype"). */
    public String key() {
        return TabularRow.normalizeHeader(name);
    }
}
