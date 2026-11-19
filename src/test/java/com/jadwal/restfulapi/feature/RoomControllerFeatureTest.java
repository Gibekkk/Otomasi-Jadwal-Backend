package com.jadwal.restfulapi.feature;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.Map;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import com.jadwal.restfulapi.model.LabGroup;
import com.jadwal.restfulapi.model.Room;
import com.jadwal.restfulapi.model.User;
import com.jadwal.restfulapi.model.enums.Role;
import com.jadwal.restfulapi.repository.RoomRepository;
import com.jadwal.restfulapi.support.FeatureTestSupport;

/** {@code /api/v1/room}: baca untuk semua user yang login, tulis untuk Super Admin & PM Admin. */
class RoomControllerFeatureTest extends FeatureTestSupport {

    private static final String URL = "/api/v1/room";

    @Autowired private RoomRepository roomRepository;

    private User pmAdmin;
    private String superToken;
    private String pmToken;
    private String baaToken;
    private String prodiToken;
    private Room existingRoom;
    private LabGroup lab;

    @BeforeEach
    void setUp() {
        superToken = data.tokenFor(Role.SUPERADMIN, "room-super", null);
        pmAdmin = data.user(Role.PM, "room-pm");
        pmToken = data.token(pmAdmin);
        baaToken = data.tokenFor(Role.BAA, "room-baa", null);
        prodiToken = data.tokenFor(Role.PRODI, "room-prodi", data.category("Room Prodi", pmAdmin));
        lab = data.lab("Lab Jaringan RM", pmAdmin);
        existingRoom = data.room("R201", 35, lab, pmAdmin);
    }

    // ------------------------------------------------------------------ read

    @Test
    @DisplayName("GET /room requires a session: no token or an unknown token is 401")
    void listRequiresSession() throws Exception {
        getAs(null, URL).andExpect(status().isUnauthorized());
        getAs("not-a-real-session", URL).andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.message").value("Authentication Failed"));
    }

    @Test
    @DisplayName("GET /room is readable by any logged-in role and shows the lab type name")
    void listIsReadableByAnyRole() throws Exception {
        for (String token : new String[] { superToken, pmToken, baaToken, prodiToken }) {
            getAs(token, URL).andExpect(status().isOk())
                    .andExpect(jsonPath("$[?(@.id == '" + existingRoom.getId() + "')].labType").value("Lab Jaringan RM"));
        }
    }

    @Test
    @DisplayName("GET /room/{id} returns the room, or 404 for unknown / deleted rooms")
    void getById() throws Exception {
        getAs(pmToken, URL + "/" + existingRoom.getId()).andExpect(status().isOk())
                .andExpect(jsonPath("$.name").value("R201"))
                .andExpect(jsonPath("$.capacity").value(35));
        getAs(pmToken, URL + "/does-not-exist").andExpect(status().isNotFound())
                .andExpect(jsonPath("$.message").value("Room Not Found"));
    }

    // ---------------------------------------------------------------- create

    @Test
    @DisplayName("POST /room as PM or Super Admin creates a room, with or without a lab type")
    void createAsPmAndSuper() throws Exception {
        postAs(pmToken, URL, Map.of("name", "R202", "capacity", 25)).andExpect(status().isOk())
                .andExpect(jsonPath("$.name").value("R202"))
                .andExpect(jsonPath("$.labType").value("-"));
        postAs(superToken, URL, Map.of("name", "Lab 3", "capacity", 30, "labGroupId", lab.getId()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.labType").value("Lab Jaringan RM"));

        assertThat(roomRepository.findByNameAndDeletedAtIsNull("R202")).isPresent();
    }

    @Test
    @DisplayName("POST /room by BAA or Prodi Admin is forbidden")
    void createForbiddenForOtherRoles() throws Exception {
        for (String token : new String[] { baaToken, prodiToken }) {
            postAs(token, URL, Map.of("name", "R203", "capacity", 25)).andExpect(status().isForbidden())
                    .andExpect(jsonPath("$.message").value("Access Denied"));
        }
        assertThat(roomRepository.findByNameAndDeletedAtIsNull("R203")).isEmpty();
    }

    @Test
    @DisplayName("POST /room validates name, capacity, duplicates and the lab group")
    void createValidation() throws Exception {
        postAs(pmToken, URL, Map.of("capacity", 25)).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("Name Cannot Be NULL"));
        postAs(pmToken, URL, Map.of("name", "Too Small", "capacity", 2)).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("Capacity Must Be At Least 5"));
        postAs(pmToken, URL, Map.of("name", "R201", "capacity", 25)).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("Name Already Exist"));
        postAs(pmToken, URL, Map.of("name", "R204", "capacity", 25, "labGroupId", "nope"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("Lab Group ID Not Found"));
        postAs(pmToken, URL, Map.of("name", "x".repeat(51), "capacity", 25)).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("Name Exceeded Max Length"));
    }

    // ------------------------------------------------------------------ edit

    @Test
    @DisplayName("PUT /room/{id} updates name, capacity and clears the lab type")
    void edit() throws Exception {
        putAs(pmToken, URL + "/" + existingRoom.getId(), Map.of("name", "R201-B", "capacity", 50))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.labType").value("-"));

        Room reloaded = roomRepository.findById(existingRoom.getId()).orElseThrow();
        assertThat(reloaded.getName()).isEqualTo("R201-B");
        assertThat(reloaded.getCapacity()).isEqualTo(50);
        assertThat(reloaded.getLabGroupId()).isNull();
        assertThat(reloaded.getEditedBy().getId()).isEqualTo(pmAdmin.getId());
    }

    @Test
    @DisplayName("PUT /room/{id} rejects a name used by another room, unknown ids and other roles")
    void editValidationAndAccess() throws Exception {
        data.room("R300", pmAdmin);
        putAs(pmToken, URL + "/" + existingRoom.getId(), Map.of("name", "R300", "capacity", 50))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("Name Already Exist"));
        putAs(pmToken, URL + "/" + existingRoom.getId(), Map.of("name", "R201", "capacity", 60))
                .andExpect(status().isOk()); // nama sendiri boleh dipakai lagi
        putAs(pmToken, URL + "/nope", Map.of("name", "X", "capacity", 50)).andExpect(status().isNotFound());
        putAs(baaToken, URL + "/" + existingRoom.getId(), Map.of("name", "X", "capacity", 50))
                .andExpect(status().isForbidden());
    }

    // ---------------------------------------------------------------- delete

    @Test
    @DisplayName("DELETE /room/{id} soft deletes; the room disappears from reads but the row stays")
    void deleteSoftDeletes() throws Exception {
        deleteAs(pmToken, URL + "/" + existingRoom.getId()).andExpect(status().isOk())
                .andExpect(jsonPath("$.message").value("Room Deleted Successfully"));

        getAs(pmToken, URL + "/" + existingRoom.getId()).andExpect(status().isNotFound());
        assertThat(roomRepository.findById(existingRoom.getId()).orElseThrow().getDeletedAt()).isNotNull();
        deleteAs(pmToken, URL + "/" + existingRoom.getId()).andExpect(status().isNotFound());
    }

    @Test
    @DisplayName("DELETE /room/{id} by BAA is forbidden")
    void deleteForbiddenForBaa() throws Exception {
        deleteAs(baaToken, URL + "/" + existingRoom.getId()).andExpect(status().isForbidden());
        assertThat(roomRepository.findById(existingRoom.getId()).orElseThrow().getDeletedAt()).isNull();
    }
}
