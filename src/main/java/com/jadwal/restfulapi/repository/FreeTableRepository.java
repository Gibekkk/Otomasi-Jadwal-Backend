package com.jadwal.restfulapi.repository;

import java.util.Optional;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.transaction.annotation.Transactional;

import com.jadwal.restfulapi.model.FreeTable;

public interface FreeTableRepository extends JpaRepository<FreeTable, String> {
    Optional<FreeTable> findFirstByOrderByIdAsc();

    /**
     * Ambil lock generate secara atomik di level database. Return 1 kalau
     * berhasil, 0 kalau generate lain sudah berjalan -- mencegah dua request
     * /generate yang datang bersamaan sama-sama lolos.
     */
    @Transactional
    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("UPDATE FreeTable f SET f.isGenerating = true WHERE f.id = :id AND f.isGenerating = false")
    int acquireGenerationLock(@Param("id") String id);

    /**
     * Lepas lock generate, HANYA kalau lock masih dipegang oleh
     * timeline_generation yang dimaksud. Return 1 untuk pemanggil yang
     * "menang" -- callback generateComplete / stopGenerate dan hasil HTTP
     * call ke generator bisa datang hampir bersamaan, dan hanya satu yang
     * boleh memproses penyelesaiannya.
     */
    @Transactional
    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("UPDATE FreeTable f SET f.isGenerating = false, f.secretKey = null "
            + "WHERE f.id = :id AND f.isGenerating = true AND f.timelineGenerationId.id = :timelineGenerationId")
    int releaseGenerationLock(@Param("id") String id, @Param("timelineGenerationId") String timelineGenerationId);
}
