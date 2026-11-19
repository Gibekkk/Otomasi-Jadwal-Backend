package com.jadwal.restfulapi.feature;

import static org.hamcrest.Matchers.notNullValue;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.LocalDateTime;
import java.util.Map;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import com.jadwal.restfulapi.model.Category;
import com.jadwal.restfulapi.model.User;
import com.jadwal.restfulapi.model.enums.Role;
import com.jadwal.restfulapi.repository.CategoryRepository;
import com.jadwal.restfulapi.repository.UserRepository;
import com.jadwal.restfulapi.support.FeatureTestSupport;
import com.jadwal.restfulapi.support.TestData;

/** {@code /api/v1/auth}: login, cek token, logout -- lewat AuthService & repository sungguhan. */
class AuthControllerFeatureTest extends FeatureTestSupport {

    private static final String URL = "/api/v1/auth";

    @Autowired private UserRepository userRepository;
    @Autowired private CategoryRepository categoryRepository;

    private User superAdmin;

    @BeforeEach
    void setUp() {
        superAdmin = data.userWithPassword(Role.SUPERADMIN, "featuretest", null);
    }

    private Map<String, String> credentials(String username, String password) {
        return Map.of("username", username, "password", password);
    }

    private String login(String username) throws Exception {
        String response = postAs(null, URL + "/login", credentials(username, TestData.PASSWORD))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        return objectMapper.readTree(response).get("token").asText();
    }

    @Test
    @DisplayName("POST /auth/login returns a session token for correct credentials")
    void loginSucceeds() throws Exception {
        postAs(null, URL + "/login", credentials("featuretest", TestData.PASSWORD)).andExpect(status().isOk())
                .andExpect(jsonPath("$.userId").value(superAdmin.getId()))
                .andExpect(jsonPath("$.token", notNullValue()));
    }

    @Test
    @DisplayName("wrong password and unknown username get the same 403, revealing nothing")
    void wrongCredentials() throws Exception {
        postAs(null, URL + "/login", credentials("featuretest", "wrong")).andExpect(status().isForbidden())
                .andExpect(jsonPath("$.message").value("Username or Password is Incorrect"));
        postAs(null, URL + "/login", credentials("nobody", TestData.PASSWORD)).andExpect(status().isForbidden())
                .andExpect(jsonPath("$.message").value("Username or Password is Incorrect"));
    }

    @Test
    @DisplayName("missing username or password is 400")
    void missingFields() throws Exception {
        postAs(null, URL + "/login", Map.of("password", "x")).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("Username Cannot Be NULL"));
        postAs(null, URL + "/login", Map.of("username", "featuretest")).andExpect(status().isBadRequest());
    }

    @Test
    @DisplayName("deleted users and Prodi Admins whose prodi is gone cannot log in")
    void disabledAccountsCannotLogIn() throws Exception {
        User deleted = data.userWithPassword(Role.PM, "gone-pm", null);
        deleted.setDeletedAt(LocalDateTime.now());
        userRepository.save(deleted);
        postAs(null, URL + "/login", credentials("gone-pm", TestData.PASSWORD)).andExpect(status().isForbidden());

        Category prodi = data.category("Auth Prodi", superAdmin);
        data.userWithPassword(Role.PRODI, "orphan-prodi", prodi);
        prodi.setDeletedAt(LocalDateTime.now());
        categoryRepository.save(prodi);
        postAs(null, URL + "/login", credentials("orphan-prodi", TestData.PASSWORD)).andExpect(status().isForbidden());
    }

    @Test
    @DisplayName("GET /auth/check identifies the user behind a token; no or unknown token is 401")
    void check() throws Exception {
        String token = login("featuretest");
        getAs(token, URL + "/check").andExpect(status().isOk())
                .andExpect(jsonPath("$.username").value("featuretest"))
                .andExpect(jsonPath("$.role").value(Role.SUPERADMIN.toString()));
        getAs(null, URL + "/check").andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.message").value("Authentication Failed"));
        getAs("not-a-session", URL + "/check").andExpect(status().isUnauthorized());
    }

    @Test
    @DisplayName("logout invalidates the token; logging out again is 401")
    void logout() throws Exception {
        String token = login("featuretest");
        postAs(token, URL + "/logout", null).andExpect(status().isOk())
                .andExpect(jsonPath("$.message").value("Logout Successful"));
        getAs(token, URL + "/check").andExpect(status().isUnauthorized());
        postAs(token, URL + "/logout", null).andExpect(status().isUnauthorized());
    }

    @Test
    @DisplayName("each login creates a separate session: logging out one device keeps the other logged in")
    void independentSessions() throws Exception {
        String laptop = login("featuretest");
        String phone = login("featuretest");
        postAs(laptop, URL + "/logout", null).andExpect(status().isOk());
        getAs(phone, URL + "/check").andExpect(status().isOk());
    }
}
