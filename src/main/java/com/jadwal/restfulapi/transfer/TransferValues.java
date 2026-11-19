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

    private static final Set<String> TRUE_WORDS = Set.of("yes", "y", "true", "1", "ya", "iya");
    private static final Set<String> FALSE_WORDS = Set.of("no", "n", "false", "0", "tidak", "tdk");

    private TransferValues() {
    }

    /** Kunci pencocokan nama: trim, huruf kecil, spasi ganda dirapatkan. */
    public static String norm(String value) {
        return value == null ? "" : value.trim().replaceAll("\\s+", " ").toLowerCase(Locale.ROOT);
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

    /** Pecah sel berisi daftar ("A; B" atau satu item per baris di dalam sel). */
    public static List<String> splitList(String value) {
        if (value == null)
            return List.of();
        return Arrays.stream(value.split("[;\\n]"))
                .map(String::trim)
                .filter(s -> !s.isEmpty() && !s.equals("-"))
                .toList();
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
