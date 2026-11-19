package com.jadwal.restfulapi.feature;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.hasItem;
import static org.hamcrest.Matchers.not;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.HashMap;
import java.util.Map;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import com.jadwal.restfulapi.model.Category;
import com.jadwal.restfulapi.model.User;
import com.jadwal.restfulapi.model.enums.Role;
import com.jadwal.restfulapi.repository.UserRepository;
import com.jadwal.restfulapi.support.FeatureTestSupport;
import com.jadwal.restfulapi.support.TestData;
import com.jadwal.restfulapi.util.PasswordHasherMatcher;

/** {@code /api/v1/user}: hanya Super Admin; akun Super Admin sendiri tidak terlihat / tidak bisa diubah lewat sini. */
class UserControllerFeatureTest extends FeatureTestSupport {

    private static final String URL = "/api/v1/user";

    @Autowired private UserRepository userRepository;
    @Autowired private PasswordHasherMatcher passwordHasherMatcher;

    private User superAdmin;
    private String superToken;
    private String baaToken;
    private Category informatika;
    private User pmUser;
    private User prodiUser;

    @BeforeEach
    void setUp() {
        superAdmin = data.user(Role.SUPERADMIN, "usr-super");
        superToken = data.token(superAdmin);
        baaToken = data.tokenFor(Role.BAA, "usr-baa", null);
        informatika = data.category("Informatika US", superAdmin);
        pmUser = data.userWithPassword(Role.PM, "usr-pm", null);
        prodiUser = data.userWithPassword(Role.PRODI, "usr-prodi", informatika);
    }

    private Map<String, Object> body(String username, String role, Category prodi, String password) {
        Map<String, Object> body = new HashMap<>();
        body.put("username", username);
        body.put("name", "Name " + username);
        body.put("role", role);
        if (prodi != null)
            body.put("prodiId", prodi.getId());
        if (password != null)
            body.put("password", password);
        return body;
    }

    @Test
    @DisplayName("GET /user lists users without Super Admins; only Super Admin may call it")
    void list() throws Exception {
        getAs(superToken, URL).andExpect(status().isOk())
                .andExpect(jsonPath("$[*].username", hasItem("usr-pm")))
                .andExpect(jsonPath("$[*].username", not(hasItem("usr-super"))))
                .andExpect(jsonPath("$[?(@.username == 'usr-prodi')].prodi").value("Informatika US"));
        getAs(baaToken, URL).andExpect(status().isForbidden());
        getAs(null, URL).andExpect(status().isUnauthorized());
        getAs(superToken, URL + "/" + superAdmin.getId()).andExpect(status().isNotFound());
        getAs(superToken, URL + "/" + pmUser.getId()).andExpect(status().isOk())
                .andExpect(jsonPath("$.role").value("PM Admin"));
    }

    @Test
    @DisplayName("POST /user creates an admin who can log in; Super Admin role, duplicates and bad input are rejected")
    void create() throws Exception {
        postAs(superToken, URL, body("newbaa", "BAA Admin", null, "Rahasia123")).andExpect(status().isOk())
                .andExpect(jsonPath("$.role").value("BAA Admin"));
        User created = userRepository.findByUsernameAndDeletedAtIsNull("newbaa").orElseThrow();
        assertThat(passwordHasherMatcher.matchPassword("Rahasia123", created.getPassword())).isTrue();

        postAs(superToken, URL, body("newprodi", "Prodi Admin", informatika, "Rahasia123")).andExpect(status().isOk())
                .andExpect(jsonPath("$.prodi").value("Informatika US"));

        postAs(superToken, URL, body("usr-pm", "PM Admin", null, "x")).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("Username Already Exist"));
        postAs(superToken, URL, body("boss", "Super Admin", null, "x")).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("Role Invalid"));
        postAs(superToken, URL, body("nopass", "PM Admin", null, null)).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("Password Cannot Be NULL"));
        postAs(superToken, URL, body("ab", "PM Admin", null, "x")).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("Username Must Be Between 3 To 15 Characters"));
        postAs(superToken, URL, body("badrole", "Janitor", null, "x")).andExpect(status().isBadRequest());
        postAs(superToken, URL, body("badprodi", "Prodi Admin", data.category("Plain US", false, superAdmin), "x"))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.message").value("Prodi ID Not Found"));
        postAs(baaToken, URL, body("bybaa", "PM Admin", null, "x")).andExpect(status().isForbidden());
    }

    @Test
    @DisplayName("PUT /user/{id} cannot rename a user to a username that is already taken")
    void editRejectsTakenUsername() throws Exception {
        putAs(superToken, URL + "/" + pmUser.getId(), body("usr-prodi", "PM Admin", null, null))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("Username Already Exist"));
        assertThat(userRepository.findById(pmUser.getId()).orElseThrow().getUsername()).isEqualTo("usr-pm");

        putAs(superToken, URL + "/" + pmUser.getId(), body("usr-pm2", "PM Admin", null, null)).andExpect(status().isOk());
        putAs(superToken, URL + "/" + pmUser.getId(), body("usr-pm2", "PM Admin", null, null))
                .andExpect(status().isOk()); // username sendiri boleh tetap
    }

    @Test
    @DisplayName("PUT /user/{id} keeps the password when none is sent, for every role (including Prodi Admin)")
    void editWithoutPasswordKeepsIt() throws Exception {
        putAs(superToken, URL + "/" + prodiUser.getId(), body("usr-prodi", "Prodi Admin", informatika, null))
                .andExpect(status().isOk());
        putAs(superToken, URL + "/" + pmUser.getId(), body("usr-pm", "PM Admin", null, null))
                .andExpect(status().isOk());

        assertThat(passwordHasherMatcher.matchPassword(TestData.PASSWORD,
                userRepository.findById(prodiUser.getId()).orElseThrow().getPassword())).isTrue();
        assertThat(passwordHasherMatcher.matchPassword(TestData.PASSWORD,
                userRepository.findById(pmUser.getId()).orElseThrow().getPassword())).isTrue();

        putAs(superToken, URL + "/" + pmUser.getId(), body("usr-pm", "PM Admin", null, "Baru12345")).andExpect(status().isOk());
        assertThat(passwordHasherMatcher.matchPassword("Baru12345",
                userRepository.findById(pmUser.getId()).orElseThrow().getPassword())).isTrue();
    }

    @Test
    @DisplayName("PUT /user/{id}: cannot promote to Super Admin or edit a Super Admin; invalid session is 403")
    void editGuards() throws Exception {
        putAs(superToken, URL + "/" + pmUser.getId(), body("usr-pm", "Super Admin", null, null))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.message").value("Role Invalid"));
        putAs(superToken, URL + "/" + superAdmin.getId(), body("usr-super", "PM Admin", null, null))
                .andExpect(status().isNotFound());
        putAs("not-a-session", URL + "/" + pmUser.getId(), body("usr-pm", "PM Admin", null, null))
                .andExpect(status().isForbidden()); // perilaku lama: 403, bukan 401
    }

    @Test
    @DisplayName("DELETE /user/{id} soft deletes the user and revokes their existing session token")
    void deleteRevokesSessions() throws Exception {
        String pmToken = data.token(pmUser);
        getAs(pmToken, "/api/v1/room").andExpect(status().isOk());

        deleteAs(superToken, URL + "/" + pmUser.getId()).andExpect(status().isOk())
                .andExpect(jsonPath("$.message").value("User Deleted Successfully"));

        assertThat(userRepository.findById(pmUser.getId()).orElseThrow().getDeletedAt()).isNotNull();
        getAs(pmToken, "/api/v1/room").andExpect(status().isUnauthorized());
        deleteAs(superToken, URL + "/" + superAdmin.getId()).andExpect(status().isNotFound());
        deleteAs(baaToken, URL + "/" + prodiUser.getId()).andExpect(status().isForbidden());
    }
}
