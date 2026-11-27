package com.jadwal.restfulapi.feature;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.jadwal.restfulapi.model.AcademicPeriod;
import com.jadwal.restfulapi.model.Category;
import com.jadwal.restfulapi.model.Course;
import com.jadwal.restfulapi.model.FreeTable;
import com.jadwal.restfulapi.model.Lecture;
import com.jadwal.restfulapi.model.Room;
import com.jadwal.restfulapi.model.Schedule;
import com.jadwal.restfulapi.model.TimelineGeneration;
import com.jadwal.restfulapi.model.User;
import com.jadwal.restfulapi.model.enums.Day;
import com.jadwal.restfulapi.model.enums.Role;
import com.jadwal.restfulapi.repository.AcademicPeriodRepository;
import com.jadwal.restfulapi.repository.CategoryRepository;
import com.jadwal.restfulapi.repository.CourseRepository;
import com.jadwal.restfulapi.repository.CourseScheduleRepository;
import com.jadwal.restfulapi.repository.FreeTableRepository;
import com.jadwal.restfulapi.repository.LectureLecturerRepository;
import com.jadwal.restfulapi.repository.LectureRepository;
import com.jadwal.restfulapi.repository.LecturerRepository;
import com.jadwal.restfulapi.repository.RoomRepository;
import com.jadwal.restfulapi.repository.ScheduleRepository;
import com.jadwal.restfulapi.repository.SessionRepository;
import com.jadwal.restfulapi.repository.TimelineGenerationRepository;
import com.jadwal.restfulapi.repository.UserRepository;
import com.jadwal.restfulapi.service.AlgorithmService;
import com.jadwal.restfulapi.service.FreeTableService;
import com.jadwal.restfulapi.support.TestData;

/**
 * Siklus hidup generate: /generate -> (generateComplete | stopGenerate |
 * hasil HTTP call ke generator). Generator Python di-mock; tiap test
 * mengontrol kapan & bagaimana future-nya selesai.
 *
 * Sengaja TIDAK @Transactional: lock generate memakai UPDATE bersyarat di
 * database, dan itu yang ingin diuji. Data dibersihkan di @AfterEach.
 */
@SpringBootTest
@AutoConfigureMockMvc
class TimelineGenerationFeatureTest {

    private static final String BASE_URL = "/api/v1/timeline";

    @MockBean private AlgorithmService algorithmService;

    @Autowired private MockMvc mockMvc;
    @Autowired private JdbcTemplate jdbcTemplate;
    @Autowired private UserRepository userRepository;
    @Autowired private SessionRepository sessionRepository;
    @Autowired private CategoryRepository categoryRepository;
    @Autowired private CourseRepository courseRepository;
    @Autowired private RoomRepository roomRepository;
    @Autowired private LecturerRepository lecturerRepository;
    @Autowired private ScheduleRepository scheduleRepository;
    @Autowired private TimelineGenerationRepository timelineGenerationRepository;
    @Autowired private AcademicPeriodRepository academicPeriodRepository;
    @Autowired private CourseScheduleRepository courseScheduleRepository;
    @Autowired private LectureRepository lectureRepository;
    @Autowired private LectureLecturerRepository lectureLecturerRepository;
    @Autowired private FreeTableRepository freeTableRepository;
    @Autowired private FreeTableService freeTableService;

    private final ObjectMapper objectMapper = new ObjectMapper();

    @Autowired private TestData fx;
    private CompletableFuture<Boolean> generatorCall;
    private User admin;
    private String adminToken;
    private Course course;
    private Room room;
    private Schedule slot;
    private TimelineGeneration oldTimeline;
    private Lecture oldLecture;
    private AcademicPeriod period;

    @BeforeEach
    void setUp() {

        generatorCall = new CompletableFuture<>();
        when(algorithmService.triggerStartGenerate(anyString())).thenAnswer(invocation -> generatorCall);

        admin = fx.user(Role.SUPERADMIN, "gen-super", null);
        adminToken = fx.token(admin);
        Category category = fx.category("Gen Category", admin);
        course = fx.course("Gen Course", 2, false, category, admin);
        room = fx.room("GEN-R1", admin);
        slot = fx.sortedSchedules().get(0);
        period = fx.academicPeriod(2027, false, admin);

        oldTimeline = fx.timelineGeneration(admin);
        oldLecture = fx.lecture(oldTimeline, course, "A", false, 2, Day.MONDAY, slot, room, null);

        FreeTable freeTable = freeTableRepository.findFirstByOrderByIdAsc().orElseThrow();
        freeTable.setIsGenerating(false);
        freeTable.setSecretKey(null);
        freeTable.setTimelineGenerationId(oldTimeline);
        freeTable.setPreviousTimelineGenerationId(null);
        freeTableRepository.save(freeTable);
    }

    @AfterEach
    void tearDown() {
        jdbcTemplate.update("UPDATE free_tables SET is_generating = false, secret_key = NULL, "
                + "timeline_generation_id = NULL, previous_timeline_generation_id = NULL");
        jdbcTemplate.update("DELETE FROM lecture_lecturers");
        jdbcTemplate.update("DELETE FROM lectures");
        jdbcTemplate.update("DELETE FROM course_schedules");
        jdbcTemplate.update("DELETE FROM timeline_generations");
        jdbcTemplate.update("DELETE FROM academic_periods");
        jdbcTemplate.update("DELETE FROM courses WHERE name = 'Gen Course'");
        jdbcTemplate.update("DELETE FROM rooms WHERE name = 'GEN-R1'");
        jdbcTemplate.update("DELETE FROM categories WHERE name = 'Gen Category'");
        jdbcTemplate.update("DELETE FROM sessions WHERE user_id = ?", admin.getId());
        jdbcTemplate.update("DELETE FROM users WHERE id = ?", admin.getId());
    }

    @Test
    @DisplayName("while generating: old timeline stays visible, edits are blocked, second /generate is refused")
    void generatingKeepsOldTimelineAndLocksWrites() throws Exception {
        startGeneration().andExpect(status().isOk()).andExpect(jsonPath("$.isGenerating").value(true));

        FreeTable freeTable = freeTable();
        assertThat(freeTable.getIsGenerating()).isTrue();
        assertThat(freeTable.getTimelineGenerationId().getId()).isNotEqualTo(oldTimeline.getId());
        assertThat(freeTable.getPreviousTimelineGenerationId().getId()).isEqualTo(oldTimeline.getId());

        mockMvc.perform(get(BASE_URL + "/lectures"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.monday[0].id").value(oldLecture.getId()));

        mockMvc.perform(put(BASE_URL + "/lecture/" + oldLecture.getId())
                .header("Token", adminToken).contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isConflict());

        // RequestInterceptor memblok semua POST selama generate (409); lock
        // atomik di FreeTableService adalah lapis kedua untuk request yang
        // datang bersamaan sebelum flag-nya ter-commit.
        startGeneration().andExpect(status().isConflict());
    }

    @Test
    @DisplayName("generateComplete with a wrong key is rejected and keeps the lock")
    void generateCompleteWrongKey() throws Exception {
        startGeneration().andExpect(status().isOk());

        mockMvc.perform(post(BASE_URL + "/generateComplete").contentType(MediaType.TEXT_PLAIN).content("nope"))
                .andExpect(status().isUnauthorized());
        assertThat(freeTable().getIsGenerating()).isTrue();
    }

    @Test
    @DisplayName("generateComplete with schedules switches to the new timeline and unlocks")
    void generateCompleteSwitchesTimeline() throws Exception {
        startGeneration().andExpect(status().isOk());
        FreeTable generating = freeTable();
        TimelineGeneration newTimeline = generating.getTimelineGenerationId();
        Lecture newLecture = fx.lecture(newTimeline, course, "A", false, 2, Day.TUESDAY, slot, room, null);

        mockMvc.perform(post(BASE_URL + "/generateComplete").contentType(MediaType.TEXT_PLAIN)
                .content(generating.getSecretKey()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.isGenerating").value(false));

        FreeTable done = freeTable();
        assertThat(done.getIsGenerating()).isFalse();
        assertThat(done.getSecretKey()).isNull();
        assertThat(done.getTimelineGenerationId().getId()).isEqualTo(newTimeline.getId());
        assertThat(done.getPreviousTimelineGenerationId()).isNull();
        mockMvc.perform(get(BASE_URL + "/lectures"))
                .andExpect(jsonPath("$.tuesday[0].id").value(newLecture.getId()))
                .andExpect(jsonPath("$.monday.length()").value(0));

        // Generator kemudian membalas HTTP call-nya: harus no-op.
        generatorCall.complete(true);
        assertThat(freeTable().getTimelineGenerationId().getId()).isEqualTo(newTimeline.getId());
        assertThat(freeTable().getIsGenerating()).isFalse();
    }

    @Test
    @DisplayName("generateComplete with zero schedules keeps the previous timeline")
    void generateCompleteEmptyKeepsPreviousTimeline() throws Exception {
        startGeneration().andExpect(status().isOk());

        mockMvc.perform(post(BASE_URL + "/generateComplete").contentType(MediaType.TEXT_PLAIN)
                .content(freeTable().getSecretKey()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.isGenerating").value(false));

        FreeTable done = freeTable();
        assertThat(done.getIsGenerating()).isFalse();
        assertThat(done.getTimelineGenerationId().getId()).isEqualTo(oldTimeline.getId());
        mockMvc.perform(get(BASE_URL + "/lectures")).andExpect(jsonPath("$.monday[0].id").value(oldLecture.getId()));
    }

    @Test
    @DisplayName("stopGenerate (sent by the generator on failure) is not blocked, unlocks and restores the old timeline")
    void stopGenerateRestoresPreviousTimeline() throws Exception {
        startGeneration().andExpect(status().isOk());
        FreeTable generating = freeTable();

        Map<String, Object> stopBody = Map.of(
                "freeTableId", generating.getId(),
                "timelineGenerationId", generating.getTimelineGenerationId().getId(),
                "secretKey", generating.getSecretKey(),
                "error", "algorithm exploded");
        mockMvc.perform(post(BASE_URL + "/stopGenerate").contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(stopBody)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.isGenerating").value(false))
                .andExpect(jsonPath("$.message").value("algorithm exploded"));

        FreeTable done = freeTable();
        assertThat(done.getIsGenerating()).isFalse();
        assertThat(done.getTimelineGenerationId().getId()).isEqualTo(oldTimeline.getId());
        assertThat(done.getPreviousTimelineGenerationId()).isNull();
    }

    @Test
    @DisplayName("stopGenerate with a wrong key is rejected")
    void stopGenerateWrongKey() throws Exception {
        startGeneration().andExpect(status().isOk());
        mockMvc.perform(post(BASE_URL + "/stopGenerate").contentType(MediaType.APPLICATION_JSON)
                .content("{\"secretKey\":\"nope\"}"))
                .andExpect(status().isUnauthorized());
        assertThat(freeTable().getIsGenerating()).isTrue();
    }

    @Test
    @DisplayName("generator unreachable / error response: lock released, old timeline restored")
    void generatorFailureWithoutCallbackUnlocks() throws Exception {
        startGeneration().andExpect(status().isOk());

        generatorCall.complete(false);

        FreeTable done = freeTable();
        assertThat(done.getIsGenerating()).isFalse();
        assertThat(done.getTimelineGenerationId().getId()).isEqualTo(oldTimeline.getId());
        startGeneration().andExpect(status().isOk());
    }

    @Test
    @DisplayName("generator succeeded but its callback never arrived: generation is still completed")
    void generatorSuccessWithoutCallbackCompletes() throws Exception {
        startGeneration().andExpect(status().isOk());
        TimelineGeneration newTimeline = freeTable().getTimelineGenerationId();
        fx.lecture(newTimeline, course, "A", false, 2, Day.TUESDAY, slot, room, null);

        generatorCall.complete(true);

        FreeTable done = freeTable();
        assertThat(done.getIsGenerating()).isFalse();
        assertThat(done.getTimelineGenerationId().getId()).isEqualTo(newTimeline.getId());
    }

    @Test
    @DisplayName("first ever generation that fails leaves no timeline instead of crashing")
    void firstGenerationFailureWithoutPrevious() throws Exception {
        jdbcTemplate.update("UPDATE free_tables SET timeline_generation_id = NULL");
        startGeneration().andExpect(status().isOk());

        generatorCall.complete(false);

        assertThat(freeTable().getIsGenerating()).isFalse();
        mockMvc.perform(get(BASE_URL + "/lectures")).andExpect(status().isOk());
    }

    @Test
    @DisplayName("backend restarted mid-generation and the generator never reports back: lock is released, old timeline kept")
    void interruptedGenerationIsReleasedAfterTimeout() throws Exception {
        startGeneration().andExpect(status().isOk());

        freeTableService.recoverInterruptedGeneration(Runnable::run); // batas waktu dianggap sudah lewat

        FreeTable done = freeTable();
        assertThat(done.getIsGenerating()).isFalse();
        assertThat(done.getTimelineGenerationId().getId()).isEqualTo(oldTimeline.getId());
        assertThat(done.getPreviousTimelineGenerationId()).isNull();
    }

    @Test
    @DisplayName("interrupted-generation timeout is a no-op when the generator reported back in time")
    void interruptedGenerationTimeoutAfterCompletionIsNoOp() throws Exception {
        startGeneration().andExpect(status().isOk());
        List<Runnable> pending = new ArrayList<>();
        freeTableService.recoverInterruptedGeneration(pending::add);

        TimelineGeneration newTimeline = freeTable().getTimelineGenerationId();
        fx.lecture(newTimeline, course, "A", false, 2, Day.TUESDAY, slot, room, null);
        freeTableService.completeGeneration(newTimeline.getId());
        pending.forEach(Runnable::run);

        FreeTable done = freeTable();
        assertThat(done.getIsGenerating()).isFalse();
        assertThat(done.getTimelineGenerationId().getId()).isEqualTo(newTimeline.getId());
    }

    @Test
    @DisplayName("/generate requires a registered academic period; typed-in year/semester alone is refused")
    void generateRequiresAcademicPeriod() throws Exception {
        mockMvc.perform(post(BASE_URL + "/generate")
                .header("Token", adminToken)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"academicYear\":2026,\"isOdd\":true}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("Academic Period Cannot Be NULL"));
        mockMvc.perform(post(BASE_URL + "/generate")
                .header("Token", adminToken)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"academicPeriodId\":\"does-not-exist\"}"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.message").value("Academic Period Not Found"));
        assertThat(freeTable().getIsGenerating()).isFalse();
    }

    @Test
    @DisplayName("/generate takes year + semester from the chosen period, ignoring values sent alongside it")
    void generateUsesChosenPeriod() throws Exception {
        mockMvc.perform(post(BASE_URL + "/generate")
                .header("Token", adminToken)
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(
                        Map.of("academicPeriodId", period.getId(), "academicYear", 1999, "isOdd", true))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.academicYear").value(2027))
                .andExpect(jsonPath("$.isOdd").value(false));
        TimelineGeneration started = timelineGenerationRepository
                .findById(freeTable().getTimelineGenerationId().getId()).orElseThrow();
        assertThat(started.getAcademicYear()).isEqualTo(2027);
        assertThat(started.getIsOdd()).isFalse();
    }

    @Test
    @DisplayName("/generate refuses a deleted academic period")
    void generateRefusesDeletedPeriod() throws Exception {
        period.setDeletedAt(java.time.LocalDateTime.now());
        academicPeriodRepository.save(period);
        startGeneration().andExpect(status().isNotFound());
        assertThat(freeTable().getIsGenerating()).isFalse();
    }

    private org.springframework.test.web.servlet.ResultActions startGeneration() throws Exception {
        return mockMvc.perform(post(BASE_URL + "/generate")
                .header("Token", adminToken)
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(Map.of("academicPeriodId", period.getId()))));
    }

    private FreeTable freeTable() {
        return freeTableRepository.findFirstByOrderByIdAsc().orElseThrow();
    }
}
