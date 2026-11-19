package com.jadwal.restfulapi.transfer;

/** Masalah pada satu baris file import (row = nomor baris di Excel, 0 = seluruh file). */
public record RowError(int row, String message) {
}
