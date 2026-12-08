package com.jadwal.restfulapi.feature;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.transaction.annotation.Transactional;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.jadwal.restfulapi.model.Category;
import com.jadwal.restfulapi.model.Course;
import com.jadwal.restfulapi.model.CourseSchedule;
import com.jadwal.restfulapi.model.FreeTable;
import com.jadwal.restfulapi.model.Lecture;
import com.jadwal.restfulapi.model.LectureLecturer;
import com.jadwal.restfulapi.model.Lecturer;
import com.jadwal.restfulapi.model.Room;
import com.jadwal.restfulapi.model.Schedule;
import com.jadwal.restfulapi.model.TimelineGeneration;
import com.jadwal.restfulapi.model.User;
import com.jadwal.restfulapi.model.enums.Day;
import com.jadwal.restfulapi.model.enums.Role;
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
import com.jadwal.restfulapi.support.TestData;

import jakarta.persistence.EntityManager;

/**
 * Feature tests untuk edit / merge / split timeline
 * ({@code PUT /api/v1/timeline/lecture/{id}[/merge|/split]}).
 *
 * Persistence context di-flush + clear setelah setup dan setelah tiap
 * request, supaya assertion membaca isi database sungguhan -- sama seperti
 * request berikutnya di production.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Transactional
class TimelineEditFeatureTest {

    private static final String BASE_URL = "/api/v1/timeline";

    @Autowired private MockMvc mockMvc;
    @Autowired private TestData fx;
    @Autowired private EntityManager entityManager;
    @Autowired private UserRepository userRepository;
    @Autowired private SessionRepository sessionRepository;
    @Autowired private CategoryRepository categoryRepository;
    @Autowired private CourseRepository courseRepository;
    @Autowired private RoomRepository roomRepository;
    @Autowired private LecturerRepository lecturerRepository;
    @Autowired private ScheduleRepository scheduleRepository;
    @Autowired private TimelineGenerationRepository timelineGenerationRepository;
    @Autowired private CourseScheduleRepository courseScheduleRepository;
    @Autowired private LectureRepository lectureRepository;
    @Autowired private LectureLecturerRepository lectureLecturerRepository;
    @Autowired private FreeTableRepository freeTableRepository;

    private final ObjectMapper objectMapper = new ObjectMapper();

    private String adminToken;
    private String otherProdiToken;
    private List<Schedule> slots;
    private Room room1;
    private Room room2;
    private Lecturer lecturer1;
    private Lecturer lecturer2;
    private TimelineGeneration timeline;
    private Lecture webA;          // 3 SKS teori, Senin 07:30, room1, lecturer1
    private Lecture webB;          // kelas lain (index B) dari course yang sama
    private Lecture kalkulusA;     // course lain, TANPA dosen utama
    private Lecture praktikumLab;  // sesi lab

    @BeforeEach
    void setUp() {

        User admin = fx.user(Role.SUPERADMIN, "tl-super", null);
        adminToken = fx.token(admin);

        Category informatika = fx.category("Informatika TL", admin);
        Category other = fx.category("Other Prodi TL", admin);
        otherProdiToken = fx.token(fx.user(Role.PRODI, "tl-prodi", other));

        Course web = fx.course("Web Programming", 3, false, informatika, admin);
        Course kalkulus = fx.course("Kalkulus", 2, false, informatika, admin);
        Course praktikum = fx.course("Praktikum Web", 1, true, informatika, admin);

        room1 = fx.room("TL-R1", admin);
        room2 = fx.room("TL-R2", admin);
        lecturer1 = fx.lecturer("Dosen Satu", informatika, admin);
        lecturer2 = fx.lecturer("Dosen Dua", informatika, admin);
        timeline = fx.timelineGeneration(admin);
        slots = fx.sortedSchedules();
        assertThat(slots).hasSizeGreaterThanOrEqualTo(8);

        webA = fx.lecture(timeline, web, "A", false, 3, Day.MONDAY, slots.get(0), room1, lecturer1);
        webB = fx.lecture(timeline, web, "B", false, 2, Day.TUESDAY, slots.get(0), room1, lecturer1);
        kalkulusA = fx.lecture(timeline, kalkulus, "A", false, 2, Day.WEDNESDAY, slots.get(0), room1, null);
        praktikumLab = fx.lecture(timeline, praktikum, "A", true, 1, Day.THURSDAY, slots.get(0), room1, lecturer1);

        FreeTable freeTable = freeTableRepository.findFirstByOrderByIdAsc().orElseThrow();
        freeTable.setIsGenerating(false);
        freeTable.setTimelineGenerationId(timeline);
        freeTable.setPreviousTimelineGenerationId(null);
        freeTableRepository.save(freeTable);

        flushAndClear();
    }

    // ------------------------------------------------------------------ edit

    @Test
    @DisplayName("PUT /lecture/{id} moves the session and returns plain JSON (scheduleId is an id, not an entity)")
    void editMovesLectureAndReturnsFlatJson() throws Exception {
        perform("", webA, body(Day.FRIDAY, slots.get(2), lecturer2, room2))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(webA.getId()))
                .andExpect(jsonPath("$.scheduleId").value(slots.get(2).getId()))
                .andExpect(jsonPath("$.ruanganId").value(room2.getId()))
                .andExpect(jsonPath("$.sksCount").value(3))
                .andExpect(jsonPath("$.timeEnd").value(slots.get(4).getTimeEnd().toString() + ":00"));

        CourseSchedule cs = reload(webA).getCourseScheduleId();
        assertThat(cs.getDay()).isEqualTo(Day.FRIDAY);
        assertThat(cs.getScheduleId().getId()).isEqualTo(slots.get(2).getId());
        assertThat(cs.getRoomId().getId()).isEqualTo(room2.getId());
        assertThat(mainLecturerId(reload(webA))).isEqualTo(lecturer2.getId());
    }

    @Test
    @DisplayName("PUT /lecture/{id} on a generated lecture with no main lecturer creates one")
    void editCreatesMissingMainLecturer() throws Exception {
        perform("", kalkulusA, body(Day.WEDNESDAY, slots.get(1), lecturer2, room1))
                .andExpect(status().isOk());

        assertThat(mainLecturerId(reload(kalkulusA))).isEqualTo(lecturer2.getId());
    }

    @Test
    @DisplayName("PUT /lecture/{id} rejects a start slot that pushes the session past the last slot")
    void editRejectsOverflowingDay() throws Exception {
        Schedule last = slots.get(slots.size() - 1);
        perform("", webA, body(Day.MONDAY, last, lecturer1, room1))
                .andExpect(status().isBadRequest());

        assertThat(reload(webA).getCourseScheduleId().getScheduleId().getId()).isEqualTo(slots.get(0).getId());
    }

    @Test
    @DisplayName("PUT /lecture/{id} returns 404 for an unknown room instead of a 500")
    void editUnknownRoomIsNotFound() throws Exception {
        Map<String, Object> payload = body(Day.MONDAY, slots.get(0), lecturer1, room1);
        payload.put("roomId", "does-not-exist");
        perform("", webA, payload)
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.message").value("Room Not Found"));
    }

    @Test
    @DisplayName("PUT /lecture/{id} by a prodi admin of another prodi is forbidden")
    void editByOtherProdiIsForbidden() throws Exception {
        mockMvc.perform(put(BASE_URL + "/lecture/" + webA.getId())
                .header("Token", otherProdiToken)
                .contentType(MediaType.APPLICATION_JSON)
                .content(json(body(Day.MONDAY, slots.get(1), lecturer1, room1))))
                .andExpect(status().isForbidden());
    }

    // ----------------------------------------------------------------- split

    @Test
    @DisplayName("PUT /split carves new sessions off and the original keeps the remaining SKS")
    void splitCreatesSessionsAndKeepsRemainder() throws Exception {
        Map<String, Object> payload = body(Day.MONDAY, slots.get(0), lecturer1, room1);
        payload.put("lectureSplitDatas", List.of(splitRow(Day.THURSDAY, slots.get(3), room2, 1)));

        perform("/split", webA, payload)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.sksCount").value(2))
                .andExpect(jsonPath("$.splits.length()").value(1))
                .andExpect(jsonPath("$.splits[0].sksCount").value(1))
                .andExpect(jsonPath("$.splits[0].scheduleId").value(slots.get(3).getId()));

        assertThat(reload(webA).getCourseScheduleId().getSksCount()).isEqualTo(2);

        List<Lecture> siblings = sessionsOf(webA);
        assertThat(siblings).hasSize(1);
        Lecture split = siblings.get(0);
        assertThat(split.getCourseScheduleId().getSksCount()).isEqualTo(1);
        assertThat(split.getCourseScheduleId().getDay()).isEqualTo(Day.THURSDAY);
        assertThat(split.getCourseScheduleId().getRoomId().getId()).isEqualTo(room2.getId());
        assertThat(mainLecturerId(split)).isEqualTo(lecturer1.getId());

        // ...dan muncul di daftar kandidat merge
        mockMvc.perform(get(BASE_URL + "/lectures/" + webA.getId() + "/splits"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].id").value(split.getId()))
                .andExpect(jsonPath("$[0].scheduleId").value(slots.get(3).getId()));
    }

    @Test
    @DisplayName("PUT /split that leaves the original with 0 SKS is rejected and changes nothing")
    void splitConsumingAllSksIsRejected() throws Exception {
        Map<String, Object> payload = body(Day.MONDAY, slots.get(0), lecturer1, room1);
        payload.put("lectureSplitDatas", List.of(
                splitRow(Day.MONDAY, slots.get(0), room1, 2),
                splitRow(Day.FRIDAY, slots.get(0), room2, 1)));

        perform("/split", webA, payload).andExpect(status().isBadRequest());

        assertThat(reload(webA).getCourseScheduleId().getSksCount()).isEqualTo(3);
        assertThat(sessionsOf(webA)).isEmpty();
    }

    @Test
    @DisplayName("PUT /split with an unknown room is 404 and creates nothing (no silent partial split)")
    void splitWithUnknownRoomCreatesNothing() throws Exception {
        Map<String, Object> first = splitRow(Day.FRIDAY, slots.get(0), room2, 1);
        Map<String, Object> bad = splitRow(Day.FRIDAY, slots.get(3), room2, 1);
        bad.put("roomId", "does-not-exist");
        Map<String, Object> payload = body(Day.MONDAY, slots.get(0), lecturer1, room1);
        payload.put("lectureSplitDatas", List.of(first, bad));

        perform("/split", webA, payload).andExpect(status().isNotFound());

        assertThat(reload(webA).getCourseScheduleId().getSksCount()).isEqualTo(3);
        assertThat(sessionsOf(webA)).isEmpty();
    }

    @Test
    @DisplayName("PUT /split without split rows is a 400, not a 500")
    void splitWithoutRowsIsBadRequest() throws Exception {
        perform("/split", webA, body(Day.MONDAY, slots.get(0), lecturer1, room1))
                .andExpect(status().isBadRequest());
    }

    @Test
    @DisplayName("PUT /split on a lab session is rejected")
    void splitLabIsRejected() throws Exception {
        Map<String, Object> payload = body(Day.THURSDAY, slots.get(0), lecturer1, room1);
        payload.put("lectureSplitDatas", List.of(splitRow(Day.FRIDAY, slots.get(0), room2, 1)));
        perform("/split", praktikumLab, payload).andExpect(status().isBadRequest());
    }

    // ----------------------------------------------------------------- merge

    @Test
    @DisplayName("split then merge restores a single session with the original SKS and removes the split rows")
    void mergeUndoesSplit() throws Exception {
        Map<String, Object> splitPayload = body(Day.MONDAY, slots.get(0), lecturer1, room1);
        splitPayload.put("lectureSplitDatas", List.of(
                splitRow(Day.TUESDAY, slots.get(4), room2, 1),
                splitRow(Day.FRIDAY, slots.get(4), room2, 1)));
        perform("/split", webA, splitPayload).andExpect(status().isOk());
        List<Lecture> splits = sessionsOf(webA);
        assertThat(splits).hasSize(2);
        Set<String> splitScheduleIds = splits.stream()
                .map(l -> l.getCourseScheduleId().getId()).collect(Collectors.toSet());

        Map<String, Object> mergePayload = body(Day.MONDAY, slots.get(1), lecturer1, room1);
        mergePayload.put("lectureMergeIds", splits.stream().map(l -> Map.of("lectureId", l.getId())).toList());
        perform("/merge", webA, mergePayload)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.sksCount").value(3))
                .andExpect(jsonPath("$.scheduleId").value(slots.get(1).getId()));

        assertThat(reload(webA).getCourseScheduleId().getSksCount()).isEqualTo(3);
        assertThat(sessionsOf(webA)).isEmpty();
        for (Lecture split : splits) {
            assertThat(lectureRepository.findById(split.getId())).isEmpty();
            assertThat(lectureLecturerRepository.findAllByLectureId(split)).isEmpty();
        }
        assertThat(courseScheduleRepository.findAllById(splitScheduleIds)).isEmpty();
    }

    @Test
    @DisplayName("PUT /merge counts each merged session once, even if its id is sent twice")
    void mergeDeduplicatesIds() throws Exception {
        Map<String, Object> splitPayload = body(Day.MONDAY, slots.get(0), lecturer1, room1);
        splitPayload.put("lectureSplitDatas", List.of(splitRow(Day.TUESDAY, slots.get(4), room2, 1)));
        perform("/split", webA, splitPayload).andExpect(status().isOk());
        String splitId = sessionsOf(webA).get(0).getId();

        Map<String, Object> mergePayload = body(Day.MONDAY, slots.get(0), lecturer1, room1);
        mergePayload.put("lectureMergeIds", List.of(Map.of("lectureId", splitId), Map.of("lectureId", splitId)));
        perform("/merge", webA, mergePayload)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.sksCount").value(3));
    }

    @Test
    @DisplayName("PUT /merge with itself is rejected (previously deleted the lecture)")
    void mergeWithSelfIsRejected() throws Exception {
        Map<String, Object> payload = body(Day.MONDAY, slots.get(0), lecturer1, room1);
        payload.put("lectureMergeIds", List.of(Map.of("lectureId", webA.getId())));

        perform("/merge", webA, payload).andExpect(status().isBadRequest());

        assertThat(lectureRepository.findById(webA.getId())).isPresent();
        assertThat(reload(webA).getCourseScheduleId().getSksCount()).isEqualTo(3);
    }

    @Test
    @DisplayName("PUT /merge with a different class or course is rejected (previously merged anyway)")
    void mergeUnrelatedLectureIsRejected() throws Exception {
        for (Lecture unrelated : List.of(webB, kalkulusA)) {
            Map<String, Object> payload = body(Day.MONDAY, slots.get(0), lecturer1, room1);
            payload.put("lectureMergeIds", List.of(Map.of("lectureId", unrelated.getId())));

            perform("/merge", webA, payload).andExpect(status().isBadRequest());

            assertThat(lectureRepository.findById(unrelated.getId())).isPresent();
            assertThat(reload(webA).getCourseScheduleId().getSksCount()).isEqualTo(3);
        }
    }

    @Test
    @DisplayName("PUT /merge with an unknown lecture id is 404")
    void mergeUnknownLectureIsNotFound() throws Exception {
        Map<String, Object> payload = body(Day.MONDAY, slots.get(0), lecturer1, room1);
        payload.put("lectureMergeIds", List.of(Map.of("lectureId", "does-not-exist")));
        perform("/merge", webA, payload).andExpect(status().isNotFound());
    }

    @Test
    @DisplayName("PUT /merge whose combined block would overflow the day is rejected and changes nothing")
    void mergeOverflowIsRejected() throws Exception {
        Map<String, Object> splitPayload = body(Day.MONDAY, slots.get(0), lecturer1, room1);
        splitPayload.put("lectureSplitDatas", List.of(splitRow(Day.TUESDAY, slots.get(4), room2, 2)));
        perform("/split", webA, splitPayload).andExpect(status().isOk());
        Lecture split = sessionsOf(webA).get(0);

        // Gabungan 3 SKS mulai dari slot kedua-terakhir -> melewati slot terakhir.
        Map<String, Object> mergePayload = body(Day.MONDAY, slots.get(slots.size() - 2), lecturer1, room1);
        mergePayload.put("lectureMergeIds", List.of(Map.of("lectureId", split.getId())));
        perform("/merge", webA, mergePayload).andExpect(status().isBadRequest());

        assertThat(lectureRepository.findById(split.getId())).isPresent();
        assertThat(reload(webA).getCourseScheduleId().getSksCount()).isEqualTo(1);
        assertThat(reload(webA).getCourseScheduleId().getScheduleId().getId()).isEqualTo(slots.get(0).getId());
    }

    // ------------------------------------------------------------- conflicts

    @Test
    @DisplayName("edit into a room that is already in use at that time is rejected with 409")
    void editIntoOccupiedRoomIsConflict() throws Exception {
        // webA: Senin slot 0-2 di room1
        perform("", kalkulusA, body(Day.MONDAY, slots.get(1), lecturer2, room1))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.message").value(org.hamcrest.Matchers.containsString("Room TL-R1")));

        assertThat(reload(kalkulusA).getCourseScheduleId().getDay()).isEqualTo(Day.WEDNESDAY);
    }

    @Test
    @DisplayName("edit that double-books the main lecturer is rejected with 409")
    void editDoubleBookingLecturerIsConflict() throws Exception {
        perform("", webB, body(Day.MONDAY, slots.get(2), lecturer1, room2))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.message").value(org.hamcrest.Matchers.containsString("Dosen Satu")));
    }

    @Test
    @DisplayName("a lab stored as 1 slot blocks 3 slots: room is busy in slots 0-2, free from slot 3")
    void labOccupiesThreeSlots() throws Exception {
        // praktikumLab: Kamis, tersimpan di slot 0 dengan sks 1, room1
        perform("", kalkulusA, body(Day.THURSDAY, slots.get(2), lecturer2, room1))
                .andExpect(status().isConflict());
        perform("", kalkulusA, body(Day.THURSDAY, slots.get(3), lecturer2, room1))
                .andExpect(status().isOk());

        mockMvc.perform(get(BASE_URL + "/lectures/" + praktikumLab.getId()))
                .andExpect(jsonPath("$.timeStart").value(slots.get(0).getTimeStart().toString() + ":00"))
                .andExpect(jsonPath("$.timeEnd").value(slots.get(2).getTimeEnd().toString() + ":00"));
    }

    @Test
    @DisplayName("an unchanged edit does not conflict with the lecture's own current slot")
    void editInPlaceIsNotAConflict() throws Exception {
        perform("", webA, body(Day.MONDAY, slots.get(0), lecturer1, room1)).andExpect(status().isOk());
    }

    @Test
    @DisplayName("split pieces that overlap each other (same lecturer) are rejected with 409")
    void splitPiecesOverlappingEachOtherIsConflict() throws Exception {
        Map<String, Object> payload = body(Day.MONDAY, slots.get(0), lecturer1, room1);
        payload.put("lectureSplitDatas", List.of(splitRow(Day.MONDAY, slots.get(1), room2, 1)));

        perform("/split", webA, payload).andExpect(status().isConflict());

        assertThat(sessionsOf(webA)).isEmpty();
        assertThat(reload(webA).getCourseScheduleId().getSksCount()).isEqualTo(3);
    }

    @Test
    @DisplayName("GET /conflicts and hasConflict report existing overlaps in a lab's extra 2 slots")
    void existingLabOverlapIsDetected() throws Exception {
        // Seperti hasil generator: sesi lain dibooking di slot 1 Kamis, room1 --
        // padahal lab Kamis slot 0 masih berlangsung sampai slot 2.
        Course other = courseRepository.findById(kalkulusA.getCourseScheduleId().getCourseId().getId()).orElseThrow();
        Lecture clash = fx.lecture(timeline, other, "B", false, 1, Day.THURSDAY, slots.get(1), room1, lecturer2);
        flushAndClear();

        mockMvc.perform(get(BASE_URL + "/conflicts"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].type").value("ROOM"))
                .andExpect(jsonPath("$[0].resourceId").value(room1.getId()))
                .andExpect(jsonPath("$[0].lectures[*].id",
                        org.hamcrest.Matchers.containsInAnyOrder(praktikumLab.getId(), clash.getId())));

        mockMvc.perform(get(BASE_URL + "/lectures"))
                .andExpect(jsonPath("$.thursday[?(@.id == '" + clash.getId() + "')].hasConflict").value(true))
                .andExpect(jsonPath("$.thursday[?(@.id == '" + praktikumLab.getId() + "')].hasConflict").value(true))
                .andExpect(jsonPath("$.monday[?(@.id == '" + webA.getId() + "')].hasConflict").value(false));
    }

    @Test
    @DisplayName("a lab placed in the last slot (runs past the end of the day) no longer breaks the timeline: it is flagged")
    void labPastEndOfDayIsFlaggedNotFatal() throws Exception {
        Course lab = courseRepository.findById(praktikumLab.getCourseScheduleId().getCourseId().getId()).orElseThrow();
        Schedule last = slots.get(slots.size() - 1);
        Lecture lateLab = fx.lecture(timeline, lab, "B", true, 1, Day.FRIDAY, last, room2, lecturer2);
        flushAndClear();

        mockMvc.perform(get(BASE_URL + "/lectures"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.friday[0].id").value(lateLab.getId()))
                .andExpect(jsonPath("$.friday[0].timeEnd").value(org.hamcrest.Matchers.startsWith(
                        last.getTimeEnd().toString())))
                .andExpect(jsonPath("$.friday[0].hasConflict").value(true));
        mockMvc.perform(get(BASE_URL + "/lectures/" + lateLab.getId())).andExpect(status().isOk());
        mockMvc.perform(get(BASE_URL + "/conflicts"))
                .andExpect(jsonPath("$[?(@.type == 'OVERFLOW')].lectures[0].id").value(lateLab.getId()));

        // Edit harus memindahkannya ke posisi yang muat; tetap di slot terakhir ditolak.
        perform("", lateLab, body(Day.FRIDAY, last, lecturer2, room2)).andExpect(status().isBadRequest());
        perform("", lateLab, body(Day.FRIDAY, slots.get(0), lecturer2, room2)).andExpect(status().isOk());
    }

    // ------------------------------------------------------- co-lecturers

    @Test
    @DisplayName("PUT /lecture/{id} with coLecturerIds replaces the co-lecturers; GET returns them with ids, main first")
    void editReplacesCoLecturers() throws Exception {
        Lecturer lecturer3 = newLecturer("Dosen Tiga");
        fx.coLecturer(webA, lecturer2);
        flushAndClear();

        Map<String, Object> payload = body(Day.MONDAY, slots.get(0), lecturer1, room1);
        payload.put("coLecturerIds", List.of(lecturer3.getId()));
        perform("", webA, payload).andExpect(status().isOk());

        assertThat(mainLecturerId(reload(webA))).isEqualTo(lecturer1.getId());
        assertThat(coLecturerIds(reload(webA))).containsExactly(lecturer3.getId());

        mockMvc.perform(get(BASE_URL + "/lectures/" + webA.getId()).header("Token", adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.dosen.length()").value(2))
                .andExpect(jsonPath("$.dosen[0].lecturerId").value(lecturer1.getId()))
                .andExpect(jsonPath("$.dosen[0].isMainLecturer").value(true))
                .andExpect(jsonPath("$.dosen[1].lecturerId").value(lecturer3.getId()))
                .andExpect(jsonPath("$.dosen[1].isMainLecturer").value(false));
    }

    @Test
    @DisplayName("PUT /lecture/{id} without coLecturerIds keeps the existing co-lecturers (older clients)")
    void editWithoutCoLecturersKeepsThem() throws Exception {
        fx.coLecturer(webA, lecturer2);
        flushAndClear();

        perform("", webA, body(Day.MONDAY, slots.get(1), lecturer1, room1)).andExpect(status().isOk());

        assertThat(coLecturerIds(reload(webA))).containsExactly(lecturer2.getId());
    }

    @Test
    @DisplayName("PUT /lecture/{id} with an empty coLecturerIds removes every co-lecturer")
    void editWithEmptyCoLecturersRemovesThem() throws Exception {
        fx.coLecturer(webA, lecturer2);
        flushAndClear();

        Map<String, Object> payload = body(Day.MONDAY, slots.get(0), lecturer1, room1);
        payload.put("coLecturerIds", List.of());
        perform("", webA, payload).andExpect(status().isOk());

        assertThat(coLecturerIds(reload(webA))).isEmpty();
        assertThat(mainLecturerId(reload(webA))).isEqualTo(lecturer1.getId());
    }

    @Test
    @DisplayName("swapping main and co-lecturer leaves exactly one row per lecturer")
    void editSwapsMainAndCoLecturer() throws Exception {
        fx.coLecturer(webA, lecturer2);
        flushAndClear();

        Map<String, Object> payload = body(Day.MONDAY, slots.get(0), lecturer2, room1);
        payload.put("coLecturerIds", List.of(lecturer1.getId()));
        perform("", webA, payload).andExpect(status().isOk());

        assertThat(mainLecturerId(reload(webA))).isEqualTo(lecturer2.getId());
        assertThat(coLecturerIds(reload(webA))).containsExactly(lecturer1.getId());
        assertThat(lectureLecturerRepository.findAllByLectureId(reload(webA))).hasSize(2);
    }

    @Test
    @DisplayName("invalid co-lecturer lists are rejected and change nothing")
    void editRejectsInvalidCoLecturers() throws Exception {
        Lecturer lecturer3 = newLecturer("Dosen Tiga");
        Lecturer lecturer4 = newLecturer("Dosen Empat");
        fx.coLecturer(webA, lecturer2);
        flushAndClear();

        Map<String, Object> payload = body(Day.MONDAY, slots.get(1), lecturer1, room1);
        payload.put("coLecturerIds", List.of(lecturer1.getId()));
        perform("", webA, payload).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("The Main Lecturer Cannot Also Be A Co-Lecturer"));

        payload.put("coLecturerIds", List.of(lecturer3.getId(), lecturer3.getId()));
        perform("", webA, payload).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("Co-Lecturers Cannot Contain Duplicates"));

        payload.put("coLecturerIds", List.of(lecturer2.getId(), lecturer3.getId(), lecturer4.getId()));
        perform("", webA, payload).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("A Session Can Have At Most 3 Lecturers"));

        payload.put("coLecturerIds", List.of(lecturer3.getId(), "does-not-exist"));
        perform("", webA, payload).andExpect(status().isNotFound())
                .andExpect(jsonPath("$.message").value("Co-Lecturer Not Found: does-not-exist"));

        Lecture fresh = reload(webA);
        assertThat(fresh.getCourseScheduleId().getScheduleId().getId()).isEqualTo(slots.get(0).getId());
        assertThat(coLecturerIds(fresh)).containsExactly(lecturer2.getId());
    }

    @Test
    @DisplayName("split with new co-lecturers: the original and the new pieces all get the new lecturer set")
    void splitCopiesUpdatedCoLecturers() throws Exception {
        Lecturer lecturer3 = newLecturer("Dosen Tiga");
        flushAndClear();

        Map<String, Object> payload = body(Day.MONDAY, slots.get(0), lecturer1, room1);
        payload.put("coLecturerIds", List.of(lecturer3.getId()));
        payload.put("lectureSplitDatas", List.of(splitRow(Day.THURSDAY, slots.get(3), room2, 1)));
        perform("/split", webA, payload).andExpect(status().isOk());

        assertThat(coLecturerIds(reload(webA))).containsExactly(lecturer3.getId());
        Lecture split = sessionsOf(webA).get(0);
        assertThat(mainLecturerId(split)).isEqualTo(lecturer1.getId());
        assertThat(coLecturerIds(split)).containsExactly(lecturer3.getId());
    }

    // ------------------------------------------------------- blocked time

    @Test
    @DisplayName("edit / split into a blocked time slot is rejected with 409; other days are not affected")
    void editIntoBlockedTimeIsRejected() throws Exception {
        fx.blockedTime("Ibadah Jumat", slots.get(5), slots.get(6), userRepository.findAll().get(0), Day.FRIDAY);
        flushAndClear();

        // webA = 3 SKS: slot 3..5 menabrak blokir di slot 5
        perform("", webA, body(Day.FRIDAY, slots.get(3), lecturer1, room1))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.message").value(org.hamcrest.Matchers.startsWith("Time Slot Is Blocked By Ibadah Jumat (Friday")));
        assertThat(reload(webA).getCourseScheduleId().getDay()).isEqualTo(Day.MONDAY);

        // potongan split di jam blokir juga ditolak
        Map<String, Object> split = body(Day.MONDAY, slots.get(0), lecturer1, room1);
        split.put("lectureSplitDatas", List.of(splitRow(Day.FRIDAY, slots.get(6), room2, 1)));
        perform("/split", webA, split).andExpect(status().isConflict());
        assertThat(sessionsOf(webA)).isEmpty();

        perform("", webA, body(Day.FRIDAY, slots.get(2), lecturer1, room1)).andExpect(status().isOk()); // slot 2..4
        perform("", webA, body(Day.THURSDAY, slots.get(5), lecturer1, room2)).andExpect(status().isOk());
    }

    @Test
    @DisplayName("a lab's extra 2 slots count against a blocked time too")
    void labPaddingHitsBlockedTime() throws Exception {
        fx.blockedTime("Rapat", slots.get(5), slots.get(5), userRepository.findAll().get(0), Day.THURSDAY);
        flushAndClear();

        // lab 1 SKS di slot 3 menempati slot 3..5
        perform("", praktikumLab, body(Day.THURSDAY, slots.get(3), lecturer1, room1)).andExpect(status().isConflict());
        perform("", praktikumLab, body(Day.THURSDAY, slots.get(2), lecturer1, room1)).andExpect(status().isOk());
    }

    @Test
    @DisplayName("sessions already inside a blocked time (block created after generating) are reported as BLOCKED")
    void existingSessionInBlockedTimeIsReported() throws Exception {
        var blocked = fx.blockedTime("Upacara", slots.get(1), slots.get(1), userRepository.findAll().get(0), Day.MONDAY);
        flushAndClear();

        mockMvc.perform(get(BASE_URL + "/conflicts"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].type").value("BLOCKED"))
                .andExpect(jsonPath("$[0].resourceId").value(blocked.getId()))
                .andExpect(jsonPath("$[0].resourceName").value("Upacara"))
                .andExpect(jsonPath("$[0].lectures[0].id").value(webA.getId()));

        mockMvc.perform(get(BASE_URL + "/lectures"))
                .andExpect(jsonPath("$.monday[?(@.id == '" + webA.getId() + "')].hasConflict").value(true))
                .andExpect(jsonPath("$.tuesday[?(@.id == '" + webB.getId() + "')].hasConflict").value(false));
    }

    // --------------------------------------------------------------- helpers

    private ResultActions perform(String suffix, Lecture lecture, Map<String, Object> payload) throws Exception {
        ResultActions result = mockMvc.perform(put(BASE_URL + "/lecture/" + lecture.getId() + suffix)
                .header("Token", adminToken)
                .contentType(MediaType.APPLICATION_JSON)
                .content(json(payload)));
        flushAndClear();
        return result;
    }

    private Map<String, Object> body(Day day, Schedule schedule, Lecturer lecturer, Room room) {
        Map<String, Object> payload = new java.util.HashMap<>();
        payload.put("day", day.toString().toLowerCase());
        payload.put("scheduleId", schedule.getId());
        payload.put("lecturerId", lecturer.getId());
        payload.put("roomId", room.getId());
        return payload;
    }

    private Map<String, Object> splitRow(Day day, Schedule schedule, Room room, int sks) {
        Map<String, Object> row = new java.util.HashMap<>();
        row.put("day", day.toString().toLowerCase());
        row.put("scheduleId", schedule.getId());
        row.put("roomId", room.getId());
        row.put("sks", sks);
        return row;
    }

    private String json(Object value) throws Exception {
        return objectMapper.writeValueAsString(value);
    }

    private Lecture reload(Lecture lecture) {
        return lectureRepository.findById(lecture.getId()).orElseThrow();
    }

    /** Sesi lain dari course + index yang sama di timeline ini. */
    private List<Lecture> sessionsOf(Lecture lecture) {
        Lecture fresh = reload(lecture);
        return lectureRepository.findAllByTimelineGenerationIdAndIdNot(timeline, lecture.getId()).stream()
                .filter(l -> l.getCourseScheduleId().getCourseId().getId()
                        .equals(fresh.getCourseScheduleId().getCourseId().getId()))
                .filter(l -> l.getCourseScheduleId().getCourseIndex()
                        .equals(fresh.getCourseScheduleId().getCourseIndex()))
                .toList();
    }

    private String mainLecturerId(Lecture lecture) {
        return lectureLecturerRepository.findAllByLectureId(lecture).stream()
                .filter(LectureLecturer::getIsMainLecturer)
                .map(ll -> ll.getLecturerId().getId())
                .findFirst().orElse(null);
    }

    private List<String> coLecturerIds(Lecture lecture) {
        return lectureLecturerRepository.findAllByLectureId(lecture).stream()
                .filter(ll -> !Boolean.TRUE.equals(ll.getIsMainLecturer()))
                .map(ll -> ll.getLecturerId().getId())
                .toList();
    }

    private Lecturer newLecturer(String name) {
        Category category = reload(webA).getCourseScheduleId().getCourseId().getCategoryId();
        User by = userRepository.findAll().get(0);
        return fx.lecturer(name, category, by);
    }

    private void flushAndClear() {
        entityManager.flush();
        entityManager.clear();
    }
}
