package com.jadwal.restfulapi.feature;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.options;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.Map;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import com.jadwal.restfulapi.model.Category;
import com.jadwal.restfulapi.model.Room;
import com.jadwal.restfulapi.model.User;
import com.jadwal.restfulapi.model.enums.Role;
import com.jadwal.restfulapi.support.FeatureTestSupport;
import com.jadwal.restfulapi.support.TestData;

/**
 * RequestInterceptor: selama generate berjalan semua request tulis ditolak 409,
 * kecuali auth, user, dan callback generator. Baca (GET) dan preflight (OPTIONS)
 * tetap jalan.
 */
class RequestInterceptorFeatureTest extends FeatureTestSupport {

    private User admin;
    private String superToken;
    private Room room;
    private Category category;

    @BeforeEach
    void setUp() {
        admin = data.userWithPassword(Role.SUPERADMIN, "int-super", null);
        superToken = data.token(admin);
        room = data.room("R-INT", admin);
        category = data.category("Int Cat", false, admin);
        data.setGenerating(true);
    }

    @Test
    @DisplayName("while generating, POST/PUT/DELETE/PATCH on master data are refused with 409")
    void writesAreBlocked() throws Exception {
        postAs(superToken, "/api/v1/room", Map.of("name", "R-NEW", "capacity", 30)).andExpect(status().isConflict())
                .andExpect(jsonPath("$.message").value("Generation is In Process, Write Process Are Halted"));
        putAs(superToken, "/api/v1/room/" + room.getId(), Map.of("name", "R-X", "capacity", 30))
                .andExpect(status().isConflict());
        deleteAs(superToken, "/api/v1/category/" + category.getId()).andExpect(status().isConflict());
        patchAs(superToken, "/api/v1/course/toggle/whatever/false").andExpect(status().isConflict());
        postAs(superToken, "/api/v1/specialization", Map.of("name", "S-INT")).andExpect(status().isConflict());
    }

    @Test
    @DisplayName("while generating, reads, login/logout, user management and CORS preflight still work")
    void allowedDuringGeneration() throws Exception {
        getAs(superToken, "/api/v1/room").andExpect(status().isOk());
        getAs(null, "/api/v1/timeline/status").andExpect(status().isOk())
                .andExpect(jsonPath("$.isGenerating").value(true));
        postAs(null, "/api/v1/auth/login", Map.of("username", "int-super", "password", TestData.PASSWORD))
                .andExpect(status().isOk());
        postAs(superToken, "/api/v1/user", Map.of("username", "int-new", "name", "New", "role", "PM Admin",
                "password", "Rahasia123")).andExpect(status().isOk());
        flushAndClear();
        mockMvc.perform(options("/api/v1/room").header("Origin", "http://example.com")
                .header("Access-Control-Request-Method", "POST")).andExpect(status().isOk());
    }

    @Test
    @DisplayName("once generation is over, writes go through again")
    void writesResumeAfterGeneration() throws Exception {
        data.setGenerating(false);
        postAs(superToken, "/api/v1/room", Map.of("name", "R-AFTER", "capacity", 30)).andExpect(status().isOk());
    }
}
