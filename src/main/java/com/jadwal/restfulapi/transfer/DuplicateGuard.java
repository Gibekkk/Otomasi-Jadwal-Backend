package com.jadwal.restfulapi.transfer;

import java.util.HashMap;
import java.util.Map;

/** Menolak dua baris dalam satu file yang menunjuk data / nama yang sama. */
public class DuplicateGuard {

    private final Map<String, Integer> seen = new HashMap<>();

    public void check(String key, int row, String description) {
        Integer first = seen.putIfAbsent(key, row);
        if (first != null)
            throw new IllegalArgumentException(description + " Already Appears In Row " + first);
    }
}
