package com.jadwal.restfulapi.controller;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.ResponseEntity;
import org.springframework.mock.web.MockHttpServletRequest;

import com.jadwal.restfulapi.util.ErrorMessage;

/** Error page harus selalu membalas JSON, apa pun status code-nya. */
class CustomErrorControllerTest {

    private final CustomErrorController controller = new CustomErrorController();

    private ResponseEntity<Object> handle(Integer status) {
        MockHttpServletRequest request = new MockHttpServletRequest();
        if (status != null)
            request.setAttribute("jakarta.servlet.error.status_code", status);
        return controller.handleError(request);
    }

    @Test
    @DisplayName("413 (upload too large) returns a JSON message instead of failing")
    void payloadTooLarge() {
        ResponseEntity<Object> response = handle(413);
        assertThat(response.getStatusCode().value()).isEqualTo(413);
        assertThat(((ErrorMessage) response.getBody()).getMessage()).contains("Too Large");
    }

    @Test
    @DisplayName("status codes unknown to HTTPCode and a missing status still produce JSON")
    void unknownAndMissingStatus() {
        assertThat(handle(418).getStatusCode().value()).isEqualTo(400);
        assertThat(handle(null).getStatusCode().value()).isEqualTo(500);
        assertThat(handle(415).getStatusCode().value()).isEqualTo(415);
        assertThat(handle(404).getStatusCode().value()).isEqualTo(404);
    }
}
