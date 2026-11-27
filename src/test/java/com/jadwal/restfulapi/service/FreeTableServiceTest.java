package com.jadwal.restfulapi.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InOrder;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import com.jadwal.restfulapi.dto.GenerateDTO;
import com.jadwal.restfulapi.handler.StatusHandler;
import com.jadwal.restfulapi.model.FreeTable;
import com.jadwal.restfulapi.model.TimelineGeneration;
import com.jadwal.restfulapi.model.User;
import com.jadwal.restfulapi.repository.FreeTableRepository;
import com.jadwal.restfulapi.repository.LectureRepository;
import com.jadwal.restfulapi.repository.TimelineGenerationRepository;
import com.jadwal.restfulapi.util.PasswordHasherMatcher;

/** State machine generate (FreeTableService) tanpa database maupun generator sungguhan. */
@ExtendWith(MockitoExtension.class)
class FreeTableServiceTest {

    @Mock private FreeTableRepository freeTableRepository;
    @Mock private TimelineGenerationRepository timelineGenerationRepository;
    @Mock private LectureRepository lectureRepository;
    @Mock private AlgorithmService algorithmService;
    @Mock private PasswordHasherMatcher passwordMaker;
    @Mock private StatusHandler statusHandler;
    @Mock private GenerationDiagnosticService generationDiagnosticService;
    @InjectMocks private FreeTableService freeTableService;

    private FreeTable freeTable;
    private TimelineGeneration previous;
    private TimelineGeneration running;

    @BeforeEach
    void setUp() {
        previous = timeline("previous");
        running = timeline("running");
        freeTable = new FreeTable();
        freeTable.setId("ft");
        freeTable.setIsGenerating(false);
        freeTable.setTimelineGenerationId(previous);
        lenient().when(freeTableRepository.findFirstByOrderByIdAsc()).thenReturn(Optional.of(freeTable));
        lenient().when(freeTableRepository.findById("ft")).thenReturn(Optional.of(freeTable));
        lenient().when(freeTableRepository.save(any(FreeTable.class))).thenAnswer(i -> i.getArgument(0));
        lenient().when(passwordMaker.hashPassword(anyString())).thenReturn("secret");
    }

    // ------------------------------------------------------------------ start

    @Test
    @DisplayName("start: refuses when the atomic lock is already taken, without creating a timeline")
    void startRefusedWhenLocked() {
        when(freeTableRepository.acquireGenerationLock("ft")).thenReturn(0);
        assertThatThrownBy(() -> freeTableService.startGenerating(freeTable, new GenerateDTO(null, 2026, true), new User()))
                .isInstanceOf(IllegalStateException.class).hasMessage("Generation In Process");
        verify(timelineGenerationRepository, never()).save(any());
        verify(algorithmService, never()).triggerStartGenerate(anyString());
    }

    @Test
    @DisplayName("start: remembers the previous timeline, sets the secret and broadcasts BEFORE calling the generator")
    void startSuccess() throws Exception {
        when(freeTableRepository.acquireGenerationLock("ft")).thenReturn(1);
        when(timelineGenerationRepository.save(any())).thenReturn(running);
        when(algorithmService.triggerStartGenerate("secret")).thenReturn(new CompletableFuture<>());

        FreeTable result = freeTableService.startGenerating(freeTable, new GenerateDTO(null, 2026, true), new User());

        assertThat(result.getIsGenerating()).isTrue();
        assertThat(result.getTimelineGenerationId()).isSameAs(running);
        assertThat(result.getPreviousTimelineGenerationId()).isSameAs(previous);
        assertThat(result.getSecretKey()).isEqualTo("secret");
        InOrder order = inOrder(statusHandler, algorithmService);
        order.verify(statusHandler).broadcast(contains("\"isGenerating\":true"));
        order.verify(algorithmService).triggerStartGenerate("secret");
    }

    @Test
    @DisplayName("start: a failure while setting up releases the lock again")
    void startSetupFailureUnlocks() {
        when(freeTableRepository.acquireGenerationLock("ft")).thenReturn(1);
        when(timelineGenerationRepository.save(any())).thenThrow(new IllegalStateException("db down"));

        assertThatThrownBy(() -> freeTableService.startGenerating(freeTable, new GenerateDTO(null, 2026, true), new User()))
                .hasMessage("db down");
        verify(freeTableRepository).save(argThat(ft -> !ft.getIsGenerating() && ft.getSecretKey() == null));
    }

    @Test
    @DisplayName("start: when the generator call fails without a callback, the generation is failed (safety net)")
    void generatorFailureTriggersFail() {
        CompletableFuture<Boolean> call = new CompletableFuture<>();
        when(freeTableRepository.acquireGenerationLock("ft")).thenReturn(1);
        when(timelineGenerationRepository.save(any())).thenReturn(running);
        when(algorithmService.triggerStartGenerate("secret")).thenReturn(call);
        when(freeTableRepository.releaseGenerationLock("ft", "running")).thenReturn(1);

        freeTableService.startGenerating(freeTable, new GenerateDTO(null, 2026, true), new User());
        call.complete(false);

        assertThat(freeTable.getTimelineGenerationId()).isSameAs(previous);
        assertThat(freeTable.getPreviousTimelineGenerationId()).isNull();
    }

    // ----------------------------------------------------------------- finish

    @Test
    @DisplayName("complete: keeps the new timeline when it produced lectures")
    void completeKeepsNewTimeline() {
        generating();
        when(freeTableRepository.releaseGenerationLock("ft", "running")).thenReturn(1);
        when(lectureRepository.countByTimelineGenerationId_Id("running")).thenReturn(12L);

        Optional<FreeTable> result = freeTableService.completeGeneration("running");

        assertThat(result).isPresent();
        assertThat(freeTable.getTimelineGenerationId()).isSameAs(running);
        assertThat(freeTable.getPreviousTimelineGenerationId()).isNull();
    }

    @Test
    @DisplayName("complete: an empty result restores the previous timeline and says so")
    void completeEmptyRestoresPrevious() throws Exception {
        generating();
        when(freeTableRepository.releaseGenerationLock("ft", "running")).thenReturn(1);
        when(lectureRepository.countByTimelineGenerationId_Id("running")).thenReturn(0L);

        freeTableService.completeGeneration("running");

        assertThat(freeTable.getTimelineGenerationId()).isSameAs(previous);
        verify(statusHandler).broadcast(contains(FreeTableService.MESSAGE_GENERATION_EMPTY));
    }

    @Test
    @DisplayName("complete: an empty result explains why, using the running generation's semester")
    void completeEmptyExplainsWhy() throws Exception {
        generating();
        running.setIsOdd(false);
        when(freeTableRepository.releaseGenerationLock("ft", "running")).thenReturn(1);
        when(lectureRepository.countByTimelineGenerationId_Id("running")).thenReturn(0L);
        when(timelineGenerationRepository.findById("running")).thenReturn(Optional.of(running));
        when(generationDiagnosticService.explainEmptyGeneration(false))
                .thenReturn(List.of("3 Of 3 Even Semester Courses Have No Specialization", "No Rooms (Non-Lab) Available"));

        freeTableService.completeGeneration("running");

        verify(statusHandler).broadcast(contains(FreeTableService.MESSAGE_GENERATION_EMPTY
                + ": 3 Of 3 Even Semester Courses Have No Specialization; No Rooms (Non-Lab) Available"));
    }

    @Test
    @DisplayName("complete: a failing diagnosis still finishes with the plain empty message")
    void completeEmptyDiagnosisFailure() throws Exception {
        generating();
        when(freeTableRepository.releaseGenerationLock("ft", "running")).thenReturn(1);
        when(lectureRepository.countByTimelineGenerationId_Id("running")).thenReturn(0L);
        when(timelineGenerationRepository.findById("running")).thenReturn(Optional.of(running));
        when(generationDiagnosticService.explainEmptyGeneration(true)).thenThrow(new RuntimeException("db down"));

        freeTableService.completeGeneration("running");

        assertThat(freeTable.getTimelineGenerationId()).isSameAs(previous);
        verify(statusHandler).broadcast(contains(FreeTableService.MESSAGE_GENERATION_EMPTY));
    }

    @Test
    @DisplayName("fail: restores the previous timeline; a second finisher (lost the race) changes nothing")
    void failAndRace() {
        generating();
        when(freeTableRepository.releaseGenerationLock("ft", "running")).thenReturn(1).thenReturn(0);

        assertThat(freeTableService.failGeneration("running", "boom")).isPresent();
        assertThat(freeTable.getTimelineGenerationId()).isSameAs(previous);

        assertThat(freeTableService.completeGeneration("running")).isEmpty();
        verify(lectureRepository, never()).countByTimelineGenerationId_Id(anyString());
    }

    @Test
    @DisplayName("fail without a previous timeline (first generation ever) does not crash")
    void failWithoutPrevious() {
        generating();
        freeTable.setPreviousTimelineGenerationId(null);
        when(freeTableRepository.releaseGenerationLock("ft", "running")).thenReturn(1);

        assertThat(freeTableService.failGeneration("running", "boom")).isPresent();
        assertThat(freeTable.getTimelineGenerationId()).isSameAs(running);
    }

    @Test
    @DisplayName("a broken WebSocket broadcast never breaks finishing a generation")
    void broadcastFailureIsTolerated() throws Exception {
        generating();
        when(freeTableRepository.releaseGenerationLock("ft", "running")).thenReturn(1);
        when(lectureRepository.countByTimelineGenerationId_Id("running")).thenReturn(3L);
        doThrow(new IOException("socket closed")).when(statusHandler).broadcast(anyString());

        assertThat(freeTableService.completeGeneration("running")).isPresent();
    }

    @Test
    @DisplayName("finishing with a null timeline id or without a free_tables row is a no-op")
    void finishGuards() {
        assertThat(freeTableService.completeGeneration(null)).isEmpty();
        when(freeTableRepository.findFirstByOrderByIdAsc()).thenReturn(Optional.empty());
        assertThat(freeTableService.failGeneration("running", "x")).isEmpty();
    }

    // --------------------------------------------------------------- recovery

    @Test
    @DisplayName("recovery after restart: schedules a release only when a generation was running")
    void recovery() {
        List<Runnable> scheduled = new ArrayList<>();
        freeTableService.recoverInterruptedGeneration(scheduled::add);
        assertThat(scheduled).isEmpty();

        generating();
        when(freeTableRepository.releaseGenerationLock("ft", "running")).thenReturn(1);
        freeTableService.recoverInterruptedGeneration(scheduled::add);
        assertThat(scheduled).hasSize(1);
        scheduled.get(0).run();
        assertThat(freeTable.getTimelineGenerationId()).isSameAs(previous);
    }

    @Test
    @DisplayName("recovery after restart: a lock without any timeline is released immediately")
    void recoveryWithoutTimeline() {
        freeTable.setIsGenerating(true);
        freeTable.setTimelineGenerationId(null);
        List<Runnable> scheduled = new ArrayList<>();

        freeTableService.recoverInterruptedGeneration(scheduled::add);

        assertThat(scheduled).isEmpty();
        assertThat(freeTable.getIsGenerating()).isFalse();
    }

    // ---------------------------------------------------------------- payload

    @Test
    @DisplayName("status payload: defaults when there is no timeline, message only when given")
    void statusPayload() {
        freeTable.setTimelineGenerationId(null);
        Map<String, Object> payload = freeTableService.buildStatusPayload(freeTable, null);
        assertThat(payload).containsEntry("isOdd", false).containsEntry("academicYear", 0).doesNotContainKey("message");
        assertThat(freeTableService.buildStatusPayload(freeTable, "hi")).containsEntry("message", "hi");
    }

    // ---------------------------------------------------------------- helpers

    private void generating() {
        freeTable.setIsGenerating(true);
        freeTable.setTimelineGenerationId(running);
        freeTable.setPreviousTimelineGenerationId(previous);
    }

    private static TimelineGeneration timeline(String id) {
        TimelineGeneration tg = new TimelineGeneration();
        tg.setId(id);
        tg.setAcademicYear(2026);
        tg.setIsOdd(true);
        return tg;
    }
}
