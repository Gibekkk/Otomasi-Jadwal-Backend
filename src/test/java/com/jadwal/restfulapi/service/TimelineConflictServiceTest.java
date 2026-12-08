package com.jadwal.restfulapi.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.when;

import java.time.LocalTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import com.jadwal.restfulapi.exception.TimelineEditException;
import com.jadwal.restfulapi.model.Course;
import com.jadwal.restfulapi.model.CourseSchedule;
import com.jadwal.restfulapi.model.Lecture;
import com.jadwal.restfulapi.model.LectureLecturer;
import com.jadwal.restfulapi.model.Lecturer;
import com.jadwal.restfulapi.model.Room;
import com.jadwal.restfulapi.model.Schedule;
import com.jadwal.restfulapi.model.TimelineGeneration;
import com.jadwal.restfulapi.model.enums.Day;
import com.jadwal.restfulapi.repository.LectureRepository;
import com.jadwal.restfulapi.util.HTTPCode;

/** Deteksi bentrok tanpa database: ruangan / dosen utama sama + slot beririsan, lab = 3 slot. */
@ExtendWith(MockitoExtension.class)
class TimelineConflictServiceTest {

    @Mock private ScheduleService scheduleService;
    @Mock private LectureRepository lectureRepository;
    @Mock private com.jadwal.restfulapi.repository.BlockedTimeRepository blockedTimeRepository;
    @InjectMocks private TimelineConflictService conflictService;

    private final List<Schedule> slots = new ArrayList<>();
    private final TimelineGeneration timeline = new TimelineGeneration();
    private final Room roomA = room("A");
    private final Room roomB = room("B");
    private final Lecturer budi = lecturer("budi");
    private final Lecturer sari = lecturer("sari");
    private int ids;

    @BeforeEach
    void setUp() {
        LocalTime start = LocalTime.of(7, 30);
        for (int i = 0; i < 6; i++)
            slots.add(new Schedule("slot" + i, start.plusMinutes(50L * i), start.plusMinutes(50L * (i + 1)), null, null));
        lenient().when(scheduleService.findAllScheduleSortedByTimeStart()).thenReturn(slots);
        timeline.setId("tg");
    }

    // ---------------------------------------------------------------- detect

    @Test
    @DisplayName("same room + overlapping slots is a ROOM conflict; adjacent slots are not")
    void roomConflict() {
        Lecture a = lecture("Web", Day.MONDAY, 0, 2, false, roomA, budi);
        Lecture b = lecture("Basis Data", Day.MONDAY, 1, 2, false, roomA, sari);
        Lecture adjacent = lecture("Kalkulus", Day.MONDAY, 3, 2, false, roomA, sari);

        assertThat(conflictService.findConflictingLectureIds(List.of(a, b, adjacent)))
                .containsExactlyInAnyOrder(a.getId(), b.getId());
        List<Map<String, Object>> conflicts = conflictService.findConflicts(List.of(a, b, adjacent));
        assertThat(conflicts).hasSize(1);
        assertThat(conflicts.get(0)).containsEntry("type", "ROOM").containsEntry("resourceName", "Room A");
    }

    @Test
    @DisplayName("same main lecturer in two rooms at once is a LECTURER conflict; other days never conflict")
    void lecturerConflictAndDays() {
        Lecture a = lecture("Web", Day.MONDAY, 0, 2, false, roomA, budi);
        Lecture b = lecture("AI", Day.MONDAY, 1, 1, false, roomB, budi);
        Lecture otherDay = lecture("AI", Day.TUESDAY, 0, 2, false, roomA, budi);

        List<Map<String, Object>> conflicts = conflictService.findConflicts(List.of(a, b, otherDay));
        assertThat(conflicts).extracting(c -> c.get("type")).containsExactly("LECTURER");
        assertThat(conflictService.findConflictingLectureIds(List.of(a, b, otherDay))).doesNotContain(otherDay.getId());
    }

    @Test
    @DisplayName("a lab stored as 1 SKS still blocks the next 2 slots")
    void labOccupiesThreeSlots() {
        Lecture lab = lecture("Praktikum", Day.WEDNESDAY, 0, 1, true, roomA, budi);
        Lecture inSlot2 = lecture("Web", Day.WEDNESDAY, 2, 1, false, roomA, sari);
        Lecture inSlot3 = lecture("AI", Day.WEDNESDAY, 3, 1, false, roomA, sari);

        assertThat(conflictService.findConflictingLectureIds(List.of(lab, inSlot2, inSlot3)))
                .containsExactlyInAnyOrder(lab.getId(), inSlot2.getId());
    }

    @Test
    @DisplayName("a session running past the last slot is flagged as OVERFLOW")
    void overflow() {
        Lecture lateLab = lecture("Praktikum", Day.FRIDAY, 5, 1, true, roomA, budi);

        assertThat(conflictService.findConflictingLectureIds(List.of(lateLab))).containsExactly(lateLab.getId());
        assertThat(conflictService.findConflicts(List.of(lateLab))).singleElement()
                .satisfies(c -> assertThat(c).containsEntry("type", "OVERFLOW"));
    }

    @Test
    @DisplayName("incomplete rows (no slot, unknown slot, zero SKS) are ignored instead of crashing")
    void incompleteRowsAreIgnored() {
        Lecture noSlot = lecture("X", Day.MONDAY, 0, 2, false, roomA, budi);
        noSlot.getCourseScheduleId().setScheduleId(null);
        Lecture unknownSlot = lecture("Y", Day.MONDAY, 0, 2, false, roomA, budi);
        unknownSlot.getCourseScheduleId().setScheduleId(new Schedule("ghost", LocalTime.NOON, LocalTime.NOON, null, null));
        Lecture zeroSks = lecture("Z", Day.MONDAY, 0, 0, false, roomA, budi);

        assertThat(conflictService.findConflictingLectureIds(List.of(noSlot, unknownSlot, zeroSks))).isEmpty();
    }

    // ---------------------------------------------------------------- guard

    @Test
    @DisplayName("assertNoConflicts rejects a proposed position that double-books a room (409 with details)")
    void assertRejectsRoomClash() {
        Lecture existing = lecture("Web", Day.MONDAY, 0, 2, false, roomA, budi);
        when(lectureRepository.findAllByTimelineGenerationId(any())).thenReturn(List.of(existing));

        assertThatThrownBy(() -> conflictService.assertNoConflicts(timeline, Set.of(),
                List.of(proposed(Day.MONDAY, 1, 1, false, roomA, sari))))
                .isInstanceOf(TimelineEditException.class)
                .hasMessageContaining("Room Room A Is Already Used By Web (A)")
                .satisfies(e -> assertThat(((TimelineEditException) e).getHttpCode()).isEqualTo(HTTPCode.CONFLICT));
    }

    @Test
    @DisplayName("assertNoConflicts rejects double-booking the main lecturer, but ignores the lecture being moved")
    void assertLecturerAndExclusions() {
        Lecture existing = lecture("Web", Day.MONDAY, 0, 2, false, roomA, budi);
        when(lectureRepository.findAllByTimelineGenerationId(any())).thenReturn(List.of(existing));

        assertThatThrownBy(() -> conflictService.assertNoConflicts(timeline, Set.of(),
                List.of(proposed(Day.MONDAY, 0, 1, false, roomB, budi))))
                .hasMessageContaining("Lecturer budi Is Already Teaching");
        assertThatCode(() -> conflictService.assertNoConflicts(timeline, Set.of(existing.getId()),
                List.of(proposed(Day.MONDAY, 0, 2, false, roomA, budi)))).doesNotThrowAnyException();
    }

    @Test
    @DisplayName("assertNoConflicts rejects proposed sessions that overlap each other (e.g. split pieces)")
    void assertProposedOverlap() {
        when(lectureRepository.findAllByTimelineGenerationId(any())).thenReturn(List.of());
        assertThatThrownBy(() -> conflictService.assertNoConflicts(timeline, Set.of(), List.of(
                proposed(Day.MONDAY, 0, 2, false, roomA, budi),
                proposed(Day.MONDAY, 1, 1, false, roomB, budi))))
                .hasMessageContaining("Sessions Overlap Each Other");
        assertThatCode(() -> conflictService.assertNoConflicts(timeline, Set.of(), List.of(
                proposed(Day.MONDAY, 0, 1, false, roomA, budi),
                proposed(Day.MONDAY, 1, 1, false, roomA, budi)))).doesNotThrowAnyException();
    }

    // -------------------------------------------------------------- helpers

    private TimelineConflictService.ProposedSession proposed(Day day, int slot, int sks, boolean isLab, Room room,
            Lecturer lecturer) {
        return new TimelineConflictService.ProposedSession("New", day, slots.get(slot), sks, isLab, room, lecturer);
    }

    private Lecture lecture(String courseName, Day day, int slot, int sks, boolean isLab, Room room, Lecturer main) {
        Course course = new Course();
        course.setId("course-" + courseName);
        course.setName(courseName);
        CourseSchedule cs = new CourseSchedule();
        cs.setCourseId(course);
        cs.setCourseIndex("A");
        cs.setDay(day);
        cs.setScheduleId(slots.get(slot));
        cs.setSksCount(sks);
        cs.setIsLab(isLab);
        cs.setRoomId(room);
        Lecture lecture = new Lecture();
        lecture.setId("lecture-" + (++ids));
        lecture.setCourseScheduleId(cs);
        lecture.setTimelineGenerationId(timeline);
        LectureLecturer ll = new LectureLecturer();
        ll.setIsMainLecturer(true);
        ll.setLecturerId(main);
        ll.setLectureId(lecture);
        lecture.getLectureLecturers().add(ll);
        return lecture;
    }

    private static Room room(String name) {
        Room room = new Room();
        room.setId("room-" + name);
        room.setName("Room " + name);
        return room;
    }

    private static Lecturer lecturer(String name) {
        Lecturer lecturer = new Lecturer();
        lecturer.setId("lecturer-" + name);
        lecturer.setName(name);
        return lecturer;
    }
}
