package com.jadwal.restfulapi.feature;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import com.jadwal.restfulapi.model.BlockedTime;
import com.jadwal.restfulapi.model.Schedule;
import com.jadwal.restfulapi.model.User;
import com.jadwal.restfulapi.model.enums.Day;
import com.jadwal.restfulapi.model.enums.Role;
import com.jadwal.restfulapi.repository.BlockedTimeRepository;
import com.jadwal.restfulapi.support.FeatureTestSupport;

/**
 * {@code /api/v1/blockedTime}: tulis untuk Super Admin & BAA, baca untuk Super,
 * BAA & Prodi Admin; plus {@code GET /api/v1/timeline/blockedTimes} publik
 * untuk tampilan timeline.
 */
class BlockedTimeControllerFeatureTest extends FeatureTestSupport {

    private static final String URL = "/api/v1/blockedTime";

    @Autowired private BlockedTimeRepository blockedTimeRepository;

    private User baa;
    private String superToken;
    private String baaToken;
    private String prodiToken;
    private String pmToken;
    private List<Schedule> slots;
    private BlockedTime existing;

    @BeforeEach
    void setUp() {
        superToken = data.tokenFor(Role.SUPERADMIN, "bt-super", null);
        baa = data.user(Role.BAA, "bt-baa");
        baaToken = data.token(baa);
        prodiToken = data.tokenFor(Role.PRODI, "bt-prodi", data.category("BT Prodi", baa));
        pmToken = data.tokenFor(Role.PM, "bt-pm", null);
        slots = data.sortedSchedules();
        existing = data.blockedTime("Ibadah Jumat", slots.get(5), slots.get(6), baa, Day.FRIDAY);
    }

    private Map<String, Object> body(String name, List<String> days, Schedule start, Schedule end) {
        Map<String, Object> body = new HashMap<>();
        body.put("name", name);
        body.put("days", days);
        body.put("startScheduleId", start == null ? null : start.getId());
        body.put("endScheduleId", end == null ? null : end.getId());
        return body;
    }

    @Test
    @DisplayName("GET list: Super, BAA & Prodi can read, PM is 403, no session is 401; public timeline endpoint needs no session")
    void readRoles() throws Exception {
        getAs(null, URL).andExpect(status().isUnauthorized());
        for (String token : new String[] { superToken, baaToken, prodiToken })
            getAs(token, URL).andExpect(status().isOk())
                    .andExpect(jsonPath("$[0].name").value("Ibadah Jumat"))
                    .andExpect(jsonPath("$[0].days[0]").value("Friday"))
                    .andExpect(jsonPath("$[0].timeStart").value(slots.get(5).getTimeStart().toString() + ":00"))
                    .andExpect(jsonPath("$[0].timeEnd").value(slots.get(6).getTimeEnd().toString() + ":00"));
        getAs(pmToken, URL).andExpect(status().isForbidden());

        getAs(null, "/api/v1/timeline/blockedTimes").andExpect(status().isOk())
                .andExpect(jsonPath("$[0].name").value("Ibadah Jumat"))
                .andExpect(jsonPath("$[0].startScheduleId").value(slots.get(5).getId()))
                .andExpect(jsonPath("$[0].createdAt").doesNotExist());
    }

    @Test
    @DisplayName("POST as BAA / Super creates it; days are de-duplicated and sorted Monday..Friday; others are 403")
    void create() throws Exception {
        postAs(baaToken, URL, body("Upacara", List.of("friday", "Monday", "monday"), slots.get(0), slots.get(1)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.days.length()").value(2))
                .andExpect(jsonPath("$.days[0]").value("Monday"))
                .andExpect(jsonPath("$.days[1]").value("Friday"));
        postAs(superToken, URL, body("Rapat Dosen", List.of("Wednesday"), slots.get(8), slots.get(8)))
                .andExpect(status().isOk());
        for (String token : new String[] { prodiToken, pmToken })
            postAs(token, URL, body("Lain", List.of("Tuesday"), slots.get(0), slots.get(0)))
                    .andExpect(status().isForbidden());
        assertThat(blockedTimeRepository.findAllByDeletedAtIsNull()).hasSize(3);
    }

    @Test
    @DisplayName("POST validates name, days, slots, order and duplicate names")
    void createValidation() throws Exception {
        postAs(baaToken, URL, body(" ", List.of("Monday"), slots.get(0), slots.get(1)))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.message").value("Name Cannot Be NULL"));
        postAs(baaToken, URL, body("X", List.of(), slots.get(0), slots.get(1)))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.message").value("Days Cannot Be Empty"));
        postAs(baaToken, URL, body("X", List.of("Sunday"), slots.get(0), slots.get(1)))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.message").value("Invalid Day: Sunday"));
        postAs(baaToken, URL, body("X", List.of("Monday"), null, slots.get(1)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("Start Schedule ID Cannot Be NULL"));
        postAs(baaToken, URL, body("X", List.of("Monday"), slots.get(3), slots.get(1)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("End Time Cannot Be Before Start Time"));
        Map<String, Object> unknown = body("X", List.of("Monday"), slots.get(0), slots.get(1));
        unknown.put("endScheduleId", "nope");
        postAs(baaToken, URL, unknown).andExpect(status().isNotFound())
                .andExpect(jsonPath("$.message").value("End Schedule Not Found"));
        postAs(baaToken, URL, body("ibadah jumat", List.of("Monday"), slots.get(0), slots.get(1)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("Blocked Time Already Exist"));
    }

    @Test
    @DisplayName("PUT edits days and range, allows keeping its own name, rejects another's name")
    void edit() throws Exception {
        data.blockedTime("Upacara", slots.get(0), slots.get(0), baa, Day.MONDAY);
        putAs(baaToken, URL + "/" + existing.getId(),
                body("Ibadah Jumat", List.of("Thursday", "Friday"), slots.get(4), slots.get(6)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.days[0]").value("Thursday"))
                .andExpect(jsonPath("$.startScheduleId").value(slots.get(4).getId()));
        BlockedTime fresh = blockedTimeRepository.findById(existing.getId()).orElseThrow();
        assertThat(fresh.getDays()).containsExactlyInAnyOrder(Day.THURSDAY, Day.FRIDAY);

        putAs(baaToken, URL + "/" + existing.getId(), body("Upacara", List.of("Friday"), slots.get(4), slots.get(6)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("Blocked Time Already Exist"));
        putAs(prodiToken, URL + "/" + existing.getId(), body("Y", List.of("Friday"), slots.get(4), slots.get(6)))
                .andExpect(status().isForbidden());
        putAs(baaToken, URL + "/nope", body("Y", List.of("Friday"), slots.get(4), slots.get(6)))
                .andExpect(status().isNotFound());
    }

    @Test
    @DisplayName("DELETE soft-deletes; it disappears from both lists and the name can be reused")
    void delete() throws Exception {
        deleteAs(prodiToken, URL + "/" + existing.getId()).andExpect(status().isForbidden());
        deleteAs(baaToken, URL + "/" + existing.getId()).andExpect(status().isOk())
                .andExpect(jsonPath("$.message").value("Blocked Time Deleted Successfully"));
        assertThat(blockedTimeRepository.findById(existing.getId()).orElseThrow().getDeletedAt()).isNotNull();
        getAs(baaToken, URL).andExpect(jsonPath("$.length()").value(0));
        getAs(null, "/api/v1/timeline/blockedTimes").andExpect(jsonPath("$.length()").value(0));
        postAs(baaToken, URL, body("Ibadah Jumat", List.of("Friday"), slots.get(5), slots.get(6)))
                .andExpect(status().isOk());
    }

    @Test
    @DisplayName("writes are refused while a timeline is generating, reads are not")
    void blockedWhileGenerating() throws Exception {
        data.setGenerating(true);
        postAs(baaToken, URL, body("Z", List.of("Monday"), slots.get(0), slots.get(0)))
                .andExpect(status().isConflict());
        getAs(baaToken, URL).andExpect(status().isOk());
    }
}
