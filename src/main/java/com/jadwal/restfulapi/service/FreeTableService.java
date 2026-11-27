package com.jadwal.restfulapi.service;

import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executor;
import java.util.concurrent.TimeUnit;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.jadwal.restfulapi.dto.GenerateDTO;
import com.jadwal.restfulapi.handler.StatusHandler;
import com.jadwal.restfulapi.model.FreeTable;
import com.jadwal.restfulapi.model.TimelineGeneration;
import com.jadwal.restfulapi.model.User;
import com.jadwal.restfulapi.repository.FreeTableRepository;
import com.jadwal.restfulapi.repository.LectureRepository;
import com.jadwal.restfulapi.repository.TimelineGenerationRepository;
import com.jadwal.restfulapi.util.PasswordHasherMatcher;

/**
 * State machine proses generate (tabel free_tables, satu baris).
 *
 * start: acquire lock atomik -> buat timeline_generation baru -> simpan
 *        timeline lama sebagai "previous" -> panggil generator (async).
 *
 * Selesai lewat SALAH SATU jalur berikut (siapa pun yang duluan; sisanya
 * no-op karena releaseGenerationLock hanya "dimenangkan" sekali):
 *   - POST /timeline/generateComplete dari generator   -> completeGeneration
 *   - POST /timeline/stopGenerate dari generator       -> failGeneration
 *   - HTTP call ke generator selesai tanpa callback    -> onGeneratorReturned
 *
 * Gagal, atau "sukses" tapi tidak ada satu pun jadwal tersimpan, maka
 * timeline lama dikembalikan supaya timeline yang tampil tidak mendadak
 * kosong.
 */
@Service
public class FreeTableService {

    static final String MESSAGE_GENERATION_EMPTY = "Generation Produced No Schedule, Previous Timeline Kept";
    static final String MESSAGE_GENERATOR_UNREACHABLE = "Generator Service Failed Or Was Unreachable";
    static final String MESSAGE_INTERRUPTED = "Generation Timed Out After The Backend Restarted";
    /** Batas tunggu callback generator setelah restart: read timeout AlgorithmService (30 menit) + jeda. */
    static final long INTERRUPTED_GENERATION_TIMEOUT_MINUTES = 35;

    @Autowired
    private FreeTableRepository freeTableRepository;

    @Autowired
    private TimelineGenerationRepository timelineGenerationRepository;

    @Autowired
    private LectureRepository lectureRepository;

    @Autowired
    private AlgorithmService algorithmService;

    @Autowired
    private PasswordHasherMatcher passwordMaker;

    @Autowired
    private StatusHandler statusHandler;

    @Autowired
    private GenerationDiagnosticService generationDiagnosticService;

    private final ObjectMapper objectMapper = new ObjectMapper();

    /**
     * Kalau backend restart saat generate berjalan, jaring pengaman onGeneratorReturned ikut hilang
     * (future-nya ada di memori). Generator masih bisa memanggil generateComplete / stopGenerate;
     * kalau sampai batas waktu tidak ada, lock dilepas dan timeline lama dikembalikan -- supaya
     * semua endpoint tulis tidak terkunci (409) selamanya.
     */
    @EventListener(ApplicationReadyEvent.class)
    public void recoverInterruptedGeneration() {
        recoverInterruptedGeneration(
                CompletableFuture.delayedExecutor(INTERRUPTED_GENERATION_TIMEOUT_MINUTES, TimeUnit.MINUTES));
    }

    /** @param delayedExecutor menjalankan pelepasan lock setelah batas waktu (test memakai executor langsung) */
    public void recoverInterruptedGeneration(Executor delayedExecutor) {
        try {
            Optional<FreeTable> freeTableOpt = findStatus();
            if (freeTableOpt.isEmpty() || !Boolean.TRUE.equals(freeTableOpt.get().getIsGenerating()))
                return;
            FreeTable freeTable = freeTableOpt.get();
            if (freeTable.getTimelineGenerationId() == null) {
                System.err.println("Generation lock found without a timeline generation, unlocking");
                forceUnlock(freeTable.getId());
                return;
            }
            String timelineGenerationId = freeTable.getTimelineGenerationId().getId();
            System.err.println("Generation " + timelineGenerationId + " was running when the backend started; it will be"
                    + " released in " + INTERRUPTED_GENERATION_TIMEOUT_MINUTES + " minutes if the generator never reports back");
            delayedExecutor.execute(() -> {
                        try {
                            // No-op kalau generate ini sudah selesai lewat callback (lock sudah dilepas).
                            failGeneration(timelineGenerationId, MESSAGE_INTERRUPTED);
                        } catch (Exception e) {
                            System.err.println("Failed To Release Interrupted Generation: " + e.getMessage());
                        }
                    });
        } catch (Exception e) {
            System.err.println("Failed To Check For An Interrupted Generation: " + e.getMessage());
        }
    }

    public Optional<FreeTable> findStatus() {
        return freeTableRepository.findFirstByOrderByIdAsc();
    }

    /**
     * @throws IllegalStateException kalau generate lain sedang berjalan
     */
    public FreeTable startGenerating(FreeTable freeTable, GenerateDTO generateDTO, User user) {
        String freeTableId = freeTable.getId();
        if (freeTableRepository.acquireGenerationLock(freeTableId) == 0)
            throw new IllegalStateException("Generation In Process");

        String secretKey;
        FreeTable updatedFreeTable;
        try {
            TimelineGeneration timelineGeneration = new TimelineGeneration();
            timelineGeneration.setAcademicYear(generateDTO.getAcademicYear());
            timelineGeneration.setGeneratedBy(user);
            timelineGeneration.setIsOdd(generateDTO.getIsOdd());
            TimelineGeneration newTimelineGeneration = timelineGenerationRepository.save(timelineGeneration);

            // Baca ulang: acquireGenerationLock meng-clear persistence
            // context, jadi entity milik caller sudah detached/basi.
            FreeTable current = freeTableRepository.findById(freeTableId).orElseThrow();
            secretKey = generateSecretKey();
            current.setIsGenerating(true);
            current.setPreviousTimelineGenerationId(current.getTimelineGenerationId());
            current.setTimelineGenerationId(newTimelineGeneration);
            current.setSecretKey(secretKey);
            updatedFreeTable = freeTableRepository.save(current);
        } catch (RuntimeException e) {
            forceUnlock(freeTableId);
            throw e;
        }

        // Broadcast status "mulai" SEBELUM memanggil generator: kalau
        // generator langsung gagal, broadcast "selesai/gagal" dari callback
        // harus datang sesudahnya, bukan tertimpa broadcast ini.
        broadcastStatus(updatedFreeTable, null);

        String timelineGenerationId = updatedFreeTable.getTimelineGenerationId().getId();
        algorithmService.triggerStartGenerate(secretKey)
                .whenComplete((success, error) -> onGeneratorReturned(timelineGenerationId,
                        error == null && Boolean.TRUE.equals(success)));
        return updatedFreeTable;
    }

    /**
     * Generator melaporkan sukses. Return empty kalau generate ini sudah
     * diselesaikan oleh jalur lain.
     */
    public Optional<FreeTable> completeGeneration(String timelineGenerationId) {
        return finishGeneration(timelineGenerationId, true, null);
    }

    /**
     * Generator melaporkan gagal. Return empty kalau generate ini sudah
     * diselesaikan oleh jalur lain.
     */
    public Optional<FreeTable> failGeneration(String timelineGenerationId, String reason) {
        return finishGeneration(timelineGenerationId, false, reason);
    }

    /**
     * Jaring pengaman setelah HTTP call ke generator selesai. Normalnya
     * generator sudah memanggil generateComplete / stopGenerate lebih dulu,
     * sehingga ini no-op.
     */
    void onGeneratorReturned(String timelineGenerationId, boolean success) {
        try {
            if (success)
                completeGeneration(timelineGenerationId);
            else
                failGeneration(timelineGenerationId, MESSAGE_GENERATOR_UNREACHABLE);
        } catch (Exception e) {
            System.err.println("Failed To Finalize Generation " + timelineGenerationId + ": " + e.getMessage());
        }
    }

    private Optional<FreeTable> finishGeneration(String timelineGenerationId, boolean reportedSuccess,
            String reason) {
        Optional<FreeTable> freeTableOpt = findStatus();
        if (freeTableOpt.isEmpty() || timelineGenerationId == null)
            return Optional.empty();
        String freeTableId = freeTableOpt.get().getId();

        if (freeTableRepository.releaseGenerationLock(freeTableId, timelineGenerationId) == 0)
            return Optional.empty();

        FreeTable freeTable = freeTableRepository.findById(freeTableId).orElseThrow();
        TimelineGeneration previous = freeTable.getPreviousTimelineGenerationId();
        String message = reason;

        boolean keepNewTimeline = reportedSuccess;
        if (reportedSuccess && lectureRepository.countByTimelineGenerationId_Id(timelineGenerationId) == 0) {
            keepNewTimeline = false;
            message = describeEmptyGeneration(timelineGenerationId);
        }
        if (!keepNewTimeline && previous != null)
            freeTable.setTimelineGenerationId(previous);

        freeTable.setPreviousTimelineGenerationId(null);
        FreeTable saved = freeTableRepository.save(freeTable);
        broadcastStatus(saved, message);
        return Optional.of(saved);
    }

    /**
     * MESSAGE_GENERATION_EMPTY + alasan (mis. "24 Of 24 Odd Semester Courses Have No
     * Specialization"). Diagnosa gagal tidak boleh menggagalkan penyelesaian generate.
     */
    private String describeEmptyGeneration(String timelineGenerationId) {
        try {
            boolean isOdd = timelineGenerationRepository.findById(timelineGenerationId)
                    .map(TimelineGeneration::getIsOdd).map(Boolean.TRUE::equals).orElse(true);
            List<String> reasons = generationDiagnosticService.explainEmptyGeneration(isOdd);
            if (reasons != null && !reasons.isEmpty())
                return MESSAGE_GENERATION_EMPTY + ": " + String.join("; ", reasons);
        } catch (Exception e) {
            System.err.println("Failed To Diagnose Empty Generation " + timelineGenerationId + ": " + e.getMessage());
        }
        return MESSAGE_GENERATION_EMPTY;
    }

    private void forceUnlock(String freeTableId) {
        freeTableRepository.findById(freeTableId).ifPresent(freeTable -> {
            freeTable.setIsGenerating(false);
            freeTable.setSecretKey(null);
            freeTableRepository.save(freeTable);
        });
    }

    public Map<String, Object> buildStatusPayload(FreeTable freeTable, String message) {
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("isGenerating", freeTable.getIsGenerating());
        payload.put("isOdd", Optional.ofNullable(freeTable.getTimelineGenerationId())
                .map(TimelineGeneration::getIsOdd).orElse(false));
        payload.put("academicYear", Optional.ofNullable(freeTable.getTimelineGenerationId())
                .map(TimelineGeneration::getAcademicYear).orElse(0));
        if (message != null)
            payload.put("message", message);
        return payload;
    }

    private void broadcastStatus(FreeTable freeTable, String message) {
        try {
            statusHandler.broadcast(objectMapper.writeValueAsString(buildStatusPayload(freeTable, message)));
        } catch (Exception e) {
            System.err.println("Failed To Broadcast Generation Status: " + e.getMessage());
        }
    }

    public String generateSecretKey() {
        String randomUUID = UUID.randomUUID().toString();
        String secretKey = passwordMaker.hashPassword(randomUUID);
        return secretKey;
    }

    // Only for testing, delete ASAP
    public FreeTable toggleGenerating(FreeTable freeTable) {
        freeTable.setIsGenerating(!freeTable.getIsGenerating());
        return freeTableRepository.save(freeTable);
    }
}
