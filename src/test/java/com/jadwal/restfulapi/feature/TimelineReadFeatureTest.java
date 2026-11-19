package com.jadwal.restfulapi.feature;

import static org.hamcrest.Matchers.hasSize;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.List;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import com.jadwal.restfulapi.model.Category;
import com.jadwal.restfulapi.model.Course;
import com.jadwal.restfulapi.model.Lecture;
import com.jadwal.restfulapi.model.Lecturer;
import com.jadwal.restfulapi.model.Room;
import com.jadwal.restfulapi.model.Schedule;
import com.jadwal.restfulapi.model.TimelineGeneration;
import com.jadwal.restfulapi.model.User;
import com.jadwal.restfulapi.model.enums.Day;
import com.jadwal.restfulapi.model.enums.Role;
import com.jadwal.restfulapi.support.FeatureTestSupport;

/** Endpoint baca timeline yang publik: lectures, lectures/{id} (canEdit), schedules, status. */
class TimelineReadFeatureTest extends FeatureTestSupport {

    private static final String URL = "/api/v1/timeline";

    private User admin;
    private Category informatika;
    private Category sipil;
    private List<Schedule> slots;
    private TimelineGeneration timeline;
    private Lecture webA;
    private Lecture labA;
    private Lecturer dosen;
    private Lecturer coDosen;

    @BeforeEach
    void setUp() {
        admin = data.user(Role.SUPERADMIN, "tlr-super");
        informatika = data.category("Informatika TR", admin);
        sipil = data.category("Sipil TR", admin);
        Course web = data.course("Web TR", 3, false, informatika, admin);
        Course lab = data.course("Praktikum TR", 1, true, informatika, admin);
        Room room = data.room("R-TR", admin);
        dosen = data.lecturer("Dosen TR", informatika, admin);
        coDosen = data.lecturer("Co Dosen TR", informatika, admin);
        slots = data.sortedSchedules();
        timeline = data.timelineGeneration(admin);
        webA = data.lecture(timeline, web, "A", false, 3, Day.MONDAY, slots.get(0), room, dosen);
        data.coLecturer(webA, coDosen);
        labA = data.lecture(timeline, lab, "A", true, 1, Day.WEDNESDAY, slots.get(4), room, null);
        data.activateTimeline(timeline);
    }

    @Test
    @DisplayName("GET /lectures groups sessions per day with times, room, lecturers and category (no login needed)")
    void lecturesAreGroupedPerDay() throws Exception {
        getAs(null, URL + "/lectures").andExpect(status().isOk())
                .andExpect(jsonPath("$.monday", hasSize(1)))
                .andExpect(jsonPath("$.tuesday", hasSize(0)))
                .andExpect(jsonPath("$.monday[0].mataKuliah").value("Web TR"))
                .andExpect(jsonPath("$.monday[0].timeStart").value(org.hamcrest.Matchers.startsWith(
                        slots.get(0).getTimeStart().toString())))
                .andExpect(jsonPath("$.monday[0].timeEnd").value(org.hamcrest.Matchers.startsWith(
                        slots.get(2).getTimeEnd().toString())))
                .andExpect(jsonPath("$.monday[0].ruangan").value("R-TR"))
                .andExpect(jsonPath("$.monday[0].kategori").value("Informatika TR"))
                .andExpect(jsonPath("$.monday[0].dosen", hasSize(2)))
                .andExpect(jsonPath("$.monday[0].dosen[?(@.isMainLecturer == true)].lecturerName").value("Dosen TR"))
                .andExpect(jsonPath("$.wednesday[0].isLab").value(true))
                .andExpect(jsonPath("$.wednesday[0].timeEnd").value(org.hamcrest.Matchers.startsWith(
                        slots.get(6).getTimeEnd().toString()))); // lab = 3 slot
    }

    @Test
    @DisplayName("GET /lectures with no active timeline returns empty days instead of failing")
    void noTimeline() throws Exception {
        data.activateTimeline(null);
        getAs(null, URL + "/lectures").andExpect(status().isOk()).andExpect(jsonPath("$.monday", hasSize(0)));
    }

    @Test
    @DisplayName("GET /lectures/{id} reports canEdit per user: own prodi / BAA / Super yes, other prodi or anonymous no")
    void canEditPerUser() throws Exception {
        String lectureUrl = URL + "/lectures/" + webA.getId();
        getAs(null, lectureUrl).andExpect(status().isOk()).andExpect(jsonPath("$.canEdit").value(false));
        getAs(data.token(admin), lectureUrl).andExpect(jsonPath("$.canEdit").value(true));
        getAs(data.tokenFor(Role.BAA, "tlr-baa", null), lectureUrl).andExpect(jsonPath("$.canEdit").value(true));
        getAs(data.tokenFor(Role.PRODI, "tlr-prodi", informatika), lectureUrl).andExpect(jsonPath("$.canEdit").value(true));
        getAs(data.tokenFor(Role.PRODI, "tlr-prodi2", sipil), lectureUrl).andExpect(jsonPath("$.canEdit").value(false));
        getAs(data.tokenFor(Role.NTHUM, "tlr-nthum", null), lectureUrl).andExpect(jsonPath("$.canEdit").value(false));
        getAs(data.tokenFor(Role.PM, "tlr-pm", null), lectureUrl).andExpect(jsonPath("$.canEdit").value(false));
        getAs(null, URL + "/lectures/nope").andExpect(status().isNotFound());
    }

    @Test
    @DisplayName("GET /lectures/{id}/splits lists the other theory sessions of the same course and class")
    void splits() throws Exception {
        Lecture webA2 = data.lecture(timeline, webA.getCourseScheduleId().getCourseId(), "A", false, 1, Day.FRIDAY,
                slots.get(0), webA.getCourseScheduleId().getRoomId(), dosen);
        getAs(null, URL + "/lectures/" + webA.getId() + "/splits").andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(1)))
                .andExpect(jsonPath("$[0].id").value(webA2.getId()));
        getAs(null, URL + "/lectures/" + labA.getId() + "/splits").andExpect(jsonPath("$", hasSize(0)));
    }

    @Test
    @DisplayName("GET /schedules and /status are public")
    void schedulesAndStatus() throws Exception {
        getAs(null, URL + "/schedules").andExpect(status().isOk()).andExpect(jsonPath("$", hasSize(slots.size())));
        getAs(null, URL + "/status").andExpect(status().isOk())
                .andExpect(jsonPath("$.isGenerating").value(false))
                .andExpect(jsonPath("$.academicYear").value(2026))
                .andExpect(jsonPath("$.isOdd").value(true));
    }
}
