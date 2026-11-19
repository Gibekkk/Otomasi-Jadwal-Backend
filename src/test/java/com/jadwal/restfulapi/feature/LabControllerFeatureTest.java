package com.jadwal.restfulapi.feature;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import com.jadwal.restfulapi.model.LabGroup;
import com.jadwal.restfulapi.model.Room;
import com.jadwal.restfulapi.model.Specialization;
import com.jadwal.restfulapi.model.User;
import com.jadwal.restfulapi.model.enums.Role;
import com.jadwal.restfulapi.repository.LabGroupRepository;
import com.jadwal.restfulapi.repository.RoomRepository;
import com.jadwal.restfulapi.support.FeatureTestSupport;

/** {@code /api/v1/lab}: baca untuk Super, PM & BAA; tulis untuk Super & BAA. */
class LabControllerFeatureTest extends FeatureTestSupport {

    private static final String URL = "/api/v1/lab";

    @Autowired private LabGroupRepository labGroupRepository;
    @Autowired private RoomRepository roomRepository;

    private User admin;
    private String superToken;
    private String baaToken;
    private String pmToken;
    private String prodiToken;
    private Specialization networking;
    private Specialization database;
    private LabGroup labNet;

    @BeforeEach
    void setUp() {
        admin = data.user(Role.SUPERADMIN, "lab-super");
        superToken = data.token(admin);
        baaToken = data.tokenFor(Role.BAA, "lab-baa", null);
        pmToken = data.tokenFor(Role.PM, "lab-pm", null);
        prodiToken = data.tokenFor(Role.PRODI, "lab-prodi", data.category("Lab Prodi", admin));
        networking = data.specialization("Networking LB", admin);
        database = data.specialization("Database LB", admin);
        labNet = data.lab("Lab Net LB", admin, networking);
    }

    @Test
    @DisplayName("GET /lab and /lab/{id} are readable by Super, PM (room lab types) and BAA (manages labs)")
    void readAccess() throws Exception {
        for (String token : new String[] { superToken, pmToken, baaToken }) {
            getAs(token, URL).andExpect(status().isOk())
                    .andExpect(jsonPath("$[?(@.id == '" + labNet.getId() + "')].name").value("Lab Net LB"));
            getAs(token, URL + "/" + labNet.getId()).andExpect(status().isOk())
                    .andExpect(jsonPath("$.name").value("Lab Net LB"));
        }
        getAs(prodiToken, URL).andExpect(status().isForbidden());
        getAs(null, URL).andExpect(status().isUnauthorized());
        getAs(baaToken, URL + "/nope").andExpect(status().isNotFound())
                .andExpect(jsonPath("$.message").value("Lab Group Not Found"));
    }

    @Test
    @DisplayName("POST /lab (BAA) creates a lab with specializations; the response already lists them")
    void create() throws Exception {
        postAs(baaToken, URL, Map.of("name", "Lab Data LB", "specializations",
                List.of(networking.getId(), database.getId())))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.name").value("Lab Data LB"));

        LabGroup created = labGroupRepository.findByDeletedAtIsNull().stream()
                .filter(l -> l.getName().equals("Lab Data LB")).findFirst().orElseThrow();
        getAs(baaToken, URL + "/" + created.getId())
                .andExpect(jsonPath("$.specializations[*]", org.hamcrest.Matchers.hasSize(2)));
    }

    @Test
    @DisplayName("POST /lab: PM cannot create; duplicate names and unknown specializations are 400")
    void createValidation() throws Exception {
        postAs(pmToken, URL, Map.of("name", "Lab PM LB")).andExpect(status().isForbidden());
        postAs(baaToken, URL, Map.of("name", "Lab Net LB")).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("Name Already Exist"));
        postAs(baaToken, URL, Map.of("name", "Lab X LB", "specializations", List.of("nope")))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("Specialization IDs Not Found: nope"));
        postAs(baaToken, URL, Map.of("specializations", List.of())).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("Name Cannot Be NULL"));
    }

    @Test
    @DisplayName("PUT /lab/{id} renames and replaces the specializations")
    void edit() throws Exception {
        putAs(baaToken, URL + "/" + labNet.getId(), Map.of("name", "Lab Net 2 LB",
                "specializations", List.of(database.getId())))
                .andExpect(status().isOk());

        getAs(baaToken, URL + "/" + labNet.getId()).andExpect(jsonPath("$.name").value("Lab Net 2 LB"))
                .andExpect(jsonPath("$.specializations[*]", org.hamcrest.Matchers.hasSize(1)));
        putAs(baaToken, URL + "/nope", Map.of("name", "X")).andExpect(status().isNotFound());
        putAs(pmToken, URL + "/" + labNet.getId(), Map.of("name", "X")).andExpect(status().isForbidden());
    }

    @Test
    @DisplayName("DELETE /lab/{id} soft deletes the lab and turns its rooms back into regular rooms")
    void deleteDetachesRooms() throws Exception {
        Room room = data.room("R-LB", 30, labNet, admin);

        deleteAs(baaToken, URL + "/" + labNet.getId()).andExpect(status().isOk())
                .andExpect(jsonPath("$.message").value("Lab Group Deleted Successfully"));

        assertThat(labGroupRepository.findById(labNet.getId()).orElseThrow().getDeletedAt()).isNotNull();
        assertThat(roomRepository.findById(room.getId()).orElseThrow().getLabGroupId()).isNull();
        getAs(pmToken, URL).andExpect(jsonPath("$[*].id", org.hamcrest.Matchers.not(
                org.hamcrest.Matchers.hasItem(labNet.getId()))));
        deleteAs(pmToken, URL + "/" + labNet.getId()).andExpect(status().isForbidden());
    }

}
