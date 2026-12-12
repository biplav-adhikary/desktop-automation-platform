package com.desktopautomation.orchestrator.health;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.desktopautomation.orchestrator.platform.security.LocalBoundaryFilter;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.HttpHeaders;
import org.springframework.test.web.servlet.MockMvc;

@SpringBootTest(
        properties = {
            "orchestrator.security.require-session-token=true",
            "orchestrator.security.session-token=test-session-token"
        })
@AutoConfigureMockMvc
class HealthControllerTest {

    @Autowired private MockMvc mockMvc;

    @Test
    void rejectsMissingSessionToken() throws Exception {
        mockMvc.perform(get("/api/v1/health"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("UNAUTHORIZED"));
    }

    @Test
    void rejectsDisallowedOrigin() throws Exception {
        mockMvc.perform(
                        get("/api/v1/health")
                                .header(HttpHeaders.ORIGIN, "https://evil.example")
                                .header(
                                        LocalBoundaryFilter.SESSION_TOKEN_HEADER,
                                        "test-session-token"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("ORIGIN_REJECTED"));
    }

    @Test
    void rejectsNonLoopbackRemoteAddress() throws Exception {
        mockMvc.perform(
                        get("/api/v1/health")
                                .with(request -> {
                                    request.setRemoteAddr("192.168.1.50");
                                    return request;
                                })
                                .header(
                                        LocalBoundaryFilter.SESSION_TOKEN_HEADER,
                                        "test-session-token"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("NON_LOOPBACK_REJECTED"));
    }

    @Test
    void returnsHealthWhenAuthenticatedFromLoopback() throws Exception {
        mockMvc.perform(
                        get("/api/v1/health")
                                .header(
                                        LocalBoundaryFilter.SESSION_TOKEN_HEADER,
                                        "test-session-token"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("UP"))
                .andExpect(jsonPath("$.service").value("desktop-automation-orchestrator"))
                .andExpect(jsonPath("$.version").value("0.1.0"))
                .andExpect(jsonPath("$.timestamp").isNotEmpty());
    }
}
