package com.jadwal.restfulapi.feature;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.hasItem;
import static org.hamcrest.Matchers.not;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import com.jadwal.restfulapi.model.Category;
import com.jadwal.restfulapi.model.Lecturer;
import com.jadwal.restfulapi.model.LecturerSchedule;
import com.jadwal.restfulapi.model.Schedule;
import com.jadwal.restfulapi.model.Specialization;
import com.jadwal.restfulapi.model.User;
import com.jadwal.restfulapi.model.enums.Day;
import com.jadwal.restfulapi.model.enums.Religion;
import com.jadwal.restfulapi.model.enums.Role;
import com.jadwal.restfulapi.repository.LecturerRepository;
import com.jadwal.restfulapi.support.FeatureTestSupport;

/**
 * {@code /api/v1/lecturer}: Super Admin semua, Prodi Admin prodinya sendiri
 * (+ melihat dosen interdisiplin), NTHUM hanya Umum / Entrepreneurship.
 * Termasuk jadwal ketersediaan dosen DLB.
 */
class LecturerControllerFeatureTest extends FeatureTestSupport {

    private static final String URL = "/api/v1/lecturer";

    @Autowired private LecturerRepository lecturerRepository;

    private User admin;
    private String superToken;
    private String prodiToken;
    private String ntHumToken;
    private String baaToken;
    private Category informatika;
    private Category sipil;
    private Category umum;
    private Specialization networking;
    private List<Schedule> slots;
    private Lecturer budi;        // Informatika
    private Lecturer sari;        // Sipil
    private Lecturer interSipil;  // Sipil, interdisiplin
    private Lecturer umumLecturer;

    @BeforeEach
    void setUp() {
        admin = data.user(Role.SUPERADMIN, "lct-super");
        superToken = data.token(admin);
        informatika = data.category("Informatika LC", admin);
        sipil = data.category("Sipil LC", admin);
        umum = data.umum();
        prodiToken = data.tokenFor(Role.PRODI, "lct-prodi", informatika);
        ntHumToken = data.tokenFor(Role.NTHUM, "lct-nthum", null);
        baaToken = data.tokenFor(Role.BAA, "lct-baa", null);
        networking = data.specialization("Networking LC", admin);
        slots = data.sortedSchedules();

        budi = data.lecturer("Budi LC", informatika, admin);
        sari = data.lecturer("Sari LC", sipil, admin);
        interSipil = data.interdisciplineLecturer("Inter LC", sipil, admin);
        umumLecturer = data.lecturer("Umum LC", umum, admin);
    }

    private Map<String, Object> body(String name, Category category) {
        Map<String, Object> body = new HashMap<>();
        body.put("name", name);
        body.put("isMale", false);
        body.put("isInterdiscipline", false);
        body.put("religion", "Catholic");
        if (category != null)
            body.put("categoryId", category.getId());
        body.put("specializations", List.of());
        body.put("schedules", List.of());
        return body;
    }

    // ------------------------------------------------------------------ read

    @Test
    @DisplayName("GET /lecturer: Prodi Admin sees own + interdisciplinary lecturers; BAA is not allowed")
    void listIsScoped() throws Exception {
        getAs(superToken, URL).andExpect(status().isOk()).andExpect(jsonPath("$[*].name", hasItem("Sari LC")));
        getAs(prodiToken, URL).andExpect(status().isOk())
                .andExpect(jsonPath("$[*].name", hasItem("Budi LC")))
                .andExpect(jsonPath("$[*].name", hasItem("Inter LC")))
                .andExpect(jsonPath("$[*].name", not(hasItem("Sari LC"))));
        getAs(ntHumToken, URL).andExpect(status().isOk());
        getAs(baaToken, URL).andExpect(status().isForbidden());
        getAs(null, URL).andExpect(status().isUnauthorized());
    }

    @Test
    @DisplayName("GET /lecturer/{id}: Prodi Admin can open own lecturers; NTHUM can open Umum / interdisciplinary ones")
    void getById() throws Exception {
        getAs(prodiToken, URL + "/" + budi.getId()).andExpect(status().isOk())
                .andExpect(jsonPath("$.name").value("Budi LC"));
        getAs(prodiToken, URL + "/" + interSipil.getId()).andExpect(status().isOk());
        getAs(prodiToken, URL + "/" + sari.getId()).andExpect(status().isNotFound());

        getAs(ntHumToken, URL + "/" + umumLecturer.getId()).andExpect(status().isOk());
        getAs(ntHumToken, URL + "/" + interSipil.getId()).andExpect(status().isOk());
        getAs(ntHumToken, URL + "/" + sari.getId()).andExpect(status().isNotFound());
        getAs(superToken, URL + "/nope").andExpect(status().isNotFound())
                .andExpect(jsonPath("$.message").value("Lecturer Not Found"));
    }

    @Test
    @DisplayName("GET /lecturer/category/{id} lists that category's lecturers plus interdisciplinary ones")
    void listByCategory() throws Exception {
        getAs(superToken, URL + "/category/" + informatika.getId()).andExpect(status().isOk())
                .andExpect(jsonPath("$[*].name", hasItem("Budi LC")))
                .andExpect(jsonPath("$[*].name", hasItem("Inter LC")))
                .andExpect(jsonPath("$[*].name", not(hasItem("Sari LC"))));
        getAs(superToken, URL + "/category/nope").andExpect(status().isNotFound());
    }

    // ---------------------------------------------------------------- create

    @Test
    @DisplayName("POST /lecturer stores specializations and DLB availability per day")
    void createWithSchedules() throws Exception {
        Map<String, Object> body = body("Dewi LC", informatika);
        body.put("specializations", List.of(networking.getId()));
        body.put("schedules", List.of(
                Map.of("day", "Monday", "scheduleIds", List.of(slots.get(0).getId(), slots.get(1).getId())),
                Map.of("day", "friday", "scheduleIds", List.of(slots.get(5).getId()))));

        postAs(superToken, URL, body).andExpect(status().isOk())
                .andExpect(jsonPath("$.religion").value("Catholic"))
                .andExpect(jsonPath("$.isMale").value(false));

        Lecturer dewi = byName("Dewi LC");
        assertThat(dewi.getReligion()).isEqualTo(Religion.CATHOLIC);
        assertThat(dewi.getLecturerSpecializations()).extracting(ls -> ls.getSpecializationId().getName())
                .containsExactly("Networking LC");
        assertThat(dewi.getLecturerSchedules()).extracting(LecturerSchedule::getDay)
                .containsExactlyInAnyOrder(Day.MONDAY, Day.FRIDAY);
        assertThat(dewi.isDlb()).isTrue();
        getAs(superToken, URL + "/" + dewi.getId()).andExpect(jsonPath("$.isDlb").value(true));
    }

    @Test
    @DisplayName("POST /lecturer: Prodi Admin is forced to own prodi, NTHUM limited to fixed categories")
    void createScoping() throws Exception {
        postAs(prodiToken, URL, body("Rina LC", sipil)).andExpect(status().isOk())
                .andExpect(jsonPath("$.category").value("Informatika LC"));
        postAs(ntHumToken, URL, body("Joko LC", umum)).andExpect(status().isOk());
        postAs(ntHumToken, URL, body("Tono LC", sipil)).andExpect(status().isForbidden())
                .andExpect(jsonPath("$.message").value("Category Not Permitted"));
        postAs(baaToken, URL, body("Baa LC", umum)).andExpect(status().isForbidden());
    }

    @Test
    @DisplayName("POST /lecturer validation gives 400 for bad religion, day, slot, gender and references")
    void createValidation() throws Exception {
        Map<String, Object> badReligion = body("X LC", informatika);
        badReligion.put("religion", "Jedi");
        postAs(superToken, URL, badReligion).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("Invalid Religion: Jedi"));

        Map<String, Object> noGender = body("X LC", informatika);
        noGender.remove("isMale");
        postAs(superToken, URL, noGender).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("Is Male Cannot Be NULL"));

        Map<String, Object> badDay = body("X LC", informatika);
        badDay.put("schedules", List.of(Map.of("day", "Saturday", "scheduleIds", List.of(slots.get(0).getId()))));
        postAs(superToken, URL, badDay).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("Invalid Day: Saturday"));

        Map<String, Object> badSlot = body("X LC", informatika);
        badSlot.put("schedules", List.of(Map.of("day", "Monday", "scheduleIds", List.of("nope"))));
        postAs(superToken, URL, badSlot).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("Schedule IDs Not Found: nope"));

        postAs(superToken, URL, body("X LC", null)).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("Category ID Cannot Be NULL"));
        Map<String, Object> badSpec = body("X LC", informatika);
        badSpec.put("specializations", List.of("nope"));
        postAs(superToken, URL, badSpec).andExpect(status().isBadRequest());

        assertThat(lecturerRepository.findAllByDeletedAtIsNull()).extracting(Lecturer::getName).doesNotContain("X LC");
    }

    @Test
    @DisplayName("lecturer names do not have to be unique")
    void namesAreNotUnique() throws Exception {
        postAs(superToken, URL, body("Budi LC", informatika)).andExpect(status().isOk());
        assertThat(lecturerRepository.findAllByDeletedAtIsNull()).filteredOn(l -> l.getName().equals("Budi LC"))
                .hasSize(2);
    }

    // ------------------------------------------------------------------ edit

    @Test
    @DisplayName("PUT /lecturer/{id} replaces specializations and availability (empty schedules = no longer DLB)")
    void editReplacesSchedules() throws Exception {
        Map<String, Object> withSchedule = body("Budi LC", informatika);
        withSchedule.put("schedules", List.of(Map.of("day", "Tuesday", "scheduleIds", List.of(slots.get(2).getId()))));
        withSchedule.put("specializations", List.of(networking.getId()));
        putAs(superToken, URL + "/" + budi.getId(), withSchedule).andExpect(status().isOk());
        assertThat(byId(budi).getLecturerSchedules()).extracting(LecturerSchedule::getDay).containsExactly(Day.TUESDAY);

        putAs(superToken, URL + "/" + budi.getId(), body("Budi Santoso LC", informatika)).andExpect(status().isOk());
        Lecturer reloaded = byId(budi);
        assertThat(reloaded.getName()).isEqualTo("Budi Santoso LC");
        assertThat(reloaded.getLecturerSchedules()).isEmpty();
        assertThat(reloaded.getLecturerSpecializations()).isEmpty();
        assertThat(reloaded.isDlb()).isFalse();
    }

    @Test
    @DisplayName("PUT /lecturer/{id}: Prodi Admin only own lecturers, NTHUM only within the fixed categories")
    void editAccess() throws Exception {
        putAs(prodiToken, URL + "/" + budi.getId(), body("Budi LC", null)).andExpect(status().isOk());
        putAs(prodiToken, URL + "/" + sari.getId(), body("Sari LC", null)).andExpect(status().isForbidden());
        putAs(prodiToken, URL + "/" + interSipil.getId(), body("Inter LC", null)).andExpect(status().isForbidden());
        putAs(ntHumToken, URL + "/" + umumLecturer.getId(), body("Umum LC", umum)).andExpect(status().isOk());
        putAs(ntHumToken, URL + "/" + umumLecturer.getId(), body("Umum LC", sipil)).andExpect(status().isForbidden());
        putAs(superToken, URL + "/nope", body("X", informatika)).andExpect(status().isNotFound());
    }

    // -------------------------------------------------------- toggle / delete

    @Test
    @DisplayName("PATCH /lecturer/toggle/{id}/false|true and DELETE follow the same access rules")
    void toggleAndDelete() throws Exception {
        patchAs(prodiToken, URL + "/toggle/" + budi.getId() + "/false").andExpect(status().isOk())
                .andExpect(jsonPath("$.isActive").value(false));
        assertThat(byId(budi).getIsActive()).isFalse();
        patchAs(prodiToken, URL + "/toggle/" + budi.getId() + "/true").andExpect(jsonPath("$.isActive").value(true));
        patchAs(prodiToken, URL + "/toggle/" + sari.getId() + "/false").andExpect(status().isForbidden());

        deleteAs(prodiToken, URL + "/" + sari.getId()).andExpect(status().isForbidden());
        deleteAs(prodiToken, URL + "/" + budi.getId()).andExpect(status().isOk())
                .andExpect(jsonPath("$.message").value("Lecturer Deleted Successfully"));
        assertThat(byId(budi).getDeletedAt()).isNotNull();
        getAs(superToken, URL + "/" + budi.getId()).andExpect(status().isNotFound());
    }

    private Lecturer byName(String name) {
        return lecturerRepository.findAllByDeletedAtIsNull().stream().filter(l -> l.getName().equals(name))
                .findFirst().orElseThrow();
    }

    private Lecturer byId(Lecturer lecturer) {
        return lecturerRepository.findById(lecturer.getId()).orElseThrow();
    }
}
