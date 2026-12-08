package com.jadwal.restfulapi.transfer;

import java.util.Arrays;
import java.util.Collection;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/** Parsing & formatting nilai sel yang dipakai bersama oleh semua import/export. */
public final class TransferValues {

    /** Pemisah daftar di dalam satu sel, mis. "Jaringan; Basis Data". */
    public static final String LIST_SEPARATOR = "; ";

    /**
     * Isi kolom ID pada baris contoh (baris 2) di template & export. Baris itu
     * selalu dilewati saat import, apa pun isinya.
     */
    public static final String EXAMPLE_MARKER = "EXAMPLE (not imported)";

    /** Penjelasan pemisah daftar untuk sheet Guide. */
    public static final String LIST_GUIDE = "Separate several values with a semicolon ( ; ). Spaces around it are optional: "
            + "\"A;B\", \"A; B\" and \"A ; B\" are the same. You can also put each value on its own line inside the cell "
            + "(Alt+Enter in Excel). Do not use a comma.";

    private static final Set<String> TRUE_WORDS = Set.of("yes", "y", "true", "1", "ya", "iya");
    private static final Set<String> FALSE_WORDS = Set.of("no", "n", "false", "0", "tidak", "tdk");

    private TransferValues() {
    }

    /**
     * Trim yang juga membuang spasi "non-breaking" (U+00A0 dsb.) yang sering ikut
     * saat menyalin dari Excel / web -- String.trim() tidak menganggapnya spasi.
     */
    public static String clean(String value) {
        if (value == null)
            return null;
        return value.replace('\u00A0', ' ').replace('\u2007', ' ').replace('\u202F', ' ').strip();
    }

    /** Kunci pencocokan nama: trim, huruf kecil, spasi ganda dirapatkan. */
    public static String norm(String value) {
        return value == null ? "" : clean(value).replaceAll("\\s+", " ").toLowerCase(Locale.ROOT);
    }

    public static String yesNo(Boolean value) {
        return value == null ? null : (value ? "Yes" : "No");
    }

    public static Boolean parseBoolean(String value, String column) {
        if (value == null)
            return null;
        String v = norm(value);
        if (TRUE_WORDS.contains(v))
            return true;
        if (FALSE_WORDS.contains(v))
            return false;
        throw new IllegalArgumentException(column + " Must Be Yes Or No (Got \"" + value + "\")");
    }

    public static Integer parseInt(String value, String column) {
        if (value == null)
            return null;
        String v = value.trim();
        // Excel kadang menyimpan angka bulat sebagai "40.0".
        if (v.matches("-?\\d+\\.0+"))
            v = v.substring(0, v.indexOf('.'));
        try {
            return Integer.parseInt(v);
        } catch (NumberFormatException e) {
            throw new IllegalArgumentException(column + " Must Be A Whole Number (Got \"" + value + "\")");
        }
    }

    public static void requireRange(int value, int min, int max, String column) {
        if (value < min || value > max)
            throw new IllegalArgumentException(column + " Must Be Between " + min + " And " + max);
    }

    /**
     * Pecah sel berisi daftar ("A; B", "A;B", "A ; B", atau satu item per baris di
     * dalam sel). Setiap item di-trim, jadi spasi di sekitar pemisah tidak berpengaruh.
     * Titik koma lebar penuh (U+FF1B) juga diterima.
     */
    public static List<String> splitList(String value) {
        if (value == null)
            return List.of();
        return Arrays.stream(value.split("[;\uFF1B\\r\\n]"))
                .map(TransferValues::clean)
                .filter(s -> !s.isEmpty() && !s.equals("-"))
                .toList();
    }

    /** Petunjuk tambahan bila item yang gagal dikenali mengandung koma (salah pemisah). */
    public static String commaHint(Collection<String> items) {
        return items.stream().anyMatch(s -> s.contains(",")) ? " (Separate Items With ; Not ,)" : "";
    }

    public static String joinList(Collection<String> values) {
        return values.stream().sorted(String.CASE_INSENSITIVE_ORDER).reduce((a, b) -> a + LIST_SEPARATOR + b)
                .orElse("");
    }

    /** "-" dipakai di tampilan tabel untuk "tidak ada"; diperlakukan sama dengan kosong. */
    public static String blankIfDash(String value) {
        return value == null || value.trim().equals("-") ? null : value;
    }
}
