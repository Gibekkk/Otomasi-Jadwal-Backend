package com.jadwal.restfulapi.transfer;

import java.util.List;

/**
 * Ringkasan import yang berhasil. {@code skipped} = baris yang menunjuk data di
 * luar wewenang user (mis. mata kuliah interdisiplin milik prodi lain yang ikut
 * ter-export), dilewati tanpa diubah.
 */
public record ImportResult(int created, int updated, List<RowError> skipped) {
}
