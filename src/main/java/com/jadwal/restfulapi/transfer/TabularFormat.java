package com.jadwal.restfulapi.transfer;

import java.util.Locale;

/** Format file yang didukung untuk import / export data tab. */
public enum TabularFormat {
    XLSX("xlsx", "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"),
    CSV("csv", "text/csv; charset=UTF-8");

    private final String extension;
    private final String contentType;

    TabularFormat(String extension, String contentType) {
        this.extension = extension;
        this.contentType = contentType;
    }

    public String getExtension() {
        return extension;
    }

    public String getContentType() {
        return contentType;
    }

    /** Parameter query ?format=..., default XLSX bila kosong. */
    public static TabularFormat fromParam(String format) {
        if (format == null || format.isBlank())
            return XLSX;
        for (TabularFormat f : values()) {
            if (f.extension.equalsIgnoreCase(format.trim()))
                return f;
        }
        throw new IllegalArgumentException("Unsupported Format: " + format + " (Use xlsx Or csv)");
    }

    /** Ditentukan dari ekstensi nama file yang di-upload. */
    public static TabularFormat fromFilename(String filename) {
        String name = filename == null ? "" : filename.trim().toLowerCase(Locale.ROOT);
        if (name.endsWith(".xlsx"))
            return XLSX;
        if (name.endsWith(".csv"))
            return CSV;
        throw new IllegalArgumentException("Unsupported File Type, Upload A .xlsx Or .csv File");
    }
}
