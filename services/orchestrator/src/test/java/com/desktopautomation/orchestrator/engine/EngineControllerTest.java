package com.desktopautomation.orchestrator.engine;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.desktopautomation.orchestrator.platform.security.LocalBoundaryFilter;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.test.web.servlet.MockMvc;

@SpringBootTest(
        properties = {
            "orchestrator.security.require-session-token=true",
            "orchestrator.security.session-token=test-session-token"
        })
@AutoConfigureMockMvc
class EngineControllerTest {

    @Autowired private MockMvc mockMvc;

    @Test
    void requiresSessionTokenForEngineStatus() throws Exception {
        mockMvc.perform(get("/api/v1/engine/status"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("UNAUTHORIZED"));
    }

    @Test
    void returnsUnconfiguredStatusGracefullyWhenNativeServerNotSet() throws Exception {
        mockMvc.perform(
                        get("/api/v1/engine/status")
                                .header(
                                        LocalBoundaryFilter.SESSION_TOKEN_HEADER,
                                        "test-session-token"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.nativeConnected").value(false));
    }
}
