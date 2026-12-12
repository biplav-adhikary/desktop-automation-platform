package com.desktopautomation.orchestrator.llm;

import static org.hamcrest.Matchers.greaterThanOrEqualTo;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.is;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.desktopautomation.orchestrator.llm.domain.ModelConnectionTestResult;
import com.desktopautomation.orchestrator.llm.domain.ModelGateway;
import com.desktopautomation.orchestrator.llm.domain.ModelLocality;
import com.desktopautomation.orchestrator.llm.domain.SecretResolverPort;
import java.nio.file.Path;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

@SpringBootTest
@AutoConfigureMockMvc
class ModelConfigAndControllerTest {

    @TempDir static Path tempDir;

    @Autowired private MockMvc mockMvc;

    @MockitoBean private SecretResolverPort secretResolver;
    @MockitoBean private ModelGateway modelGateway;

    @DynamicPropertySource
    static void registerProps(DynamicPropertyRegistry registry) {
        registry.add(
                "orchestrator.persistence.db-path",
                () -> tempDir.resolve("model-config-test.db").toString());
        registry.add("orchestrator.session.token", () -> "test-session-token");
    }

    @BeforeEach
    void setupMocks() {
        when(secretResolver.checkSecretStatuses(anyList()))
                .thenReturn(Map.of("llm.provider.default.gemini", true));
        when(modelGateway.testConnection(any(), any(), any(), any()))
                .thenReturn(
                        new ModelConnectionTestResult(
                                true,
                                "gemini",
                                "gemini-2.5-flash",
                                ModelLocality.CLOUD,
                                142L,
                                null,
                                "Connected to Google Gemini (gemini-2.5-flash).",
                                null));
    }

    @Test
    void enforcesCloudPrivacyConsentAndSingleActiveProviderPerProfile() throws Exception {
        // 1. Catalog exposes Gemini, OpenAI, and Ollama
        mockMvc.perform(
                        get("/api/v1/models/catalog")
                                .header("X-Session-Token", "test-session-token"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(greaterThanOrEqualTo(3))))
                .andExpect(jsonPath("$[0].providerId", is("gemini")));

        // 2. Activating a CLOUD provider without privacy consent is rejected (400)
        mockMvc.perform(
                        put("/api/v1/models/config")
                                .header("X-Session-Token", "test-session-token")
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(
                                        """
                                        {
                                          "providerId": "gemini",
                                          "modelId": "gemini-2.5-flash",
                                          "activate": true,
                                          "privacyAcknowledged": false
                                        }
                                        """))
                .andExpect(status().isBadRequest());

        // 3. Activating Gemini WITH privacy consent succeeds and reports hasApiKey from
        // SecretResolver
        mockMvc.perform(
                        put("/api/v1/models/config")
                                .header("X-Session-Token", "test-session-token")
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(
                                        """
                                        {
                                          "providerId": "gemini",
                                          "modelId": "gemini-2.5-flash",
                                          "activate": true,
                                          "privacyAcknowledged": true
                                        }
                                        """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.active.providerId", is("gemini")))
                .andExpect(jsonPath("$.active.modelId", is("gemini-2.5-flash")))
                .andExpect(jsonPath("$.active.hasApiKey", is(true)))
                .andExpect(jsonPath("$.active.privacyAcknowledged", is(true)));

        // 4. Activating Ollama (LOCAL) works without cloud consent and switches active provider
        mockMvc.perform(
                        put("/api/v1/models/config")
                                .header("X-Session-Token", "test-session-token")
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(
                                        """
                                        {
                                          "providerId": "ollama",
                                          "modelId": "qwen2.5:7b",
                                          "baseUrl": "http://127.0.0.1:11434",
                                          "activate": true,
                                          "privacyAcknowledged": false
                                        }
                                        """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.active.providerId", is("ollama")))
                .andExpect(jsonPath("$.active.locality", is("LOCAL")))
                .andExpect(jsonPath("$.configuredProviders", hasSize(2)));

        // 5. Connectivity test delegates cleanly
        mockMvc.perform(
                        post("/api/v1/models/test")
                                .header("X-Session-Token", "test-session-token")
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(
                                        """
                                        {
                                          "providerId": "gemini",
                                          "modelId": "gemini-2.5-flash"
                                        }
                                        """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.reachable", is(true)))
                .andExpect(jsonPath("$.latencyMs", is(142)));

        // 6. Delete provider config cleans up
        mockMvc.perform(
                        delete("/api/v1/models/config/ollama")
                                .header("X-Session-Token", "test-session-token"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.configuredProviders", hasSize(1)));
    }
}
