package com.desktopautomation.orchestrator.llm;

import static org.hamcrest.Matchers.greaterThanOrEqualTo;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.is;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.desktopautomation.orchestrator.llm.domain.ModelConnectionTestResult;
import com.desktopautomation.orchestrator.llm.domain.ModelGateway;
import com.desktopautomation.orchestrator.llm.domain.ModelLocality;
import com.desktopautomation.orchestrator.llm.domain.SecretResolverPort;
import java.nio.file.Path;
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
    void managesNamedApiKeysWithoutTouchingKeychainOnConfigReads() throws Exception {
        // 1. Catalog exposes Gemini, OpenAI, and Ollama
        mockMvc.perform(
                        get("/api/v1/models/catalog")
                                .header("X-Session-Token", "test-session-token"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(greaterThanOrEqualTo(3))))
                .andExpect(jsonPath("$[0].providerId", is("gemini")));

        // 2. Register first named Gemini API key (automatically becomes default)
        mockMvc.perform(
                        post("/api/v1/models/keys")
                                .header("X-Session-Token", "test-session-token")
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(
                                        """
                                        {
                                          "id": "key_personal01",
                                          "providerId": "gemini",
                                          "label": "Personal Free Tier",
                                          "secretRef": "llm.key.default.key_personal01",
                                          "keyHint": "AIza••••1111",
                                          "makeDefault": true
                                        }
                                        """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.apiKeys", hasSize(1)))
                .andExpect(jsonPath("$.apiKeys[0].label", is("Personal Free Tier")))
                .andExpect(jsonPath("$.apiKeys[0].isDefault", is(true)));

        // 3. Register second named Gemini API key (not default yet)
        mockMvc.perform(
                        post("/api/v1/models/keys")
                                .header("X-Session-Token", "test-session-token")
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(
                                        """
                                        {
                                          "id": "key_work000002",
                                          "providerId": "gemini",
                                          "label": "Work Billing Key",
                                          "secretRef": "llm.key.default.key_work000002",
                                          "keyHint": "AIza••••2222",
                                          "makeDefault": false
                                        }
                                        """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.apiKeys", hasSize(2)));

        // 4. Activating a CLOUD provider without privacy consent is rejected (400)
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

        // 5. Activating Gemini WITH privacy consent succeeds and reflects the default named key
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
                .andExpect(jsonPath("$.active.hasApiKey", is(true)))
                .andExpect(jsonPath("$.active.defaultKeyId", is("key_personal01")))
                .andExpect(jsonPath("$.active.defaultKeyLabel", is("Personal Free Tier")))
                .andExpect(
                        jsonPath("$.active.activeSecretRef", is("llm.key.default.key_personal01")));

        // 6. Switch default key and rename it (pure SQLite metadata operations)
        mockMvc.perform(
                        post("/api/v1/models/keys/key_work000002/default")
                                .header("X-Session-Token", "test-session-token"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.active.defaultKeyId", is("key_work000002")))
                .andExpect(
                        jsonPath("$.active.activeSecretRef", is("llm.key.default.key_work000002")));

        mockMvc.perform(
                        patch("/api/v1/models/keys/key_work000002")
                                .header("X-Session-Token", "test-session-token")
                                .contentType(MediaType.APPLICATION_JSON)
                                .content("{\"label\":\"Work Production Key\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.active.defaultKeyLabel", is("Work Production Key")));

        // 7. Deleting the default key promotes the remaining key and returns deletedSecretRef
        mockMvc.perform(
                        delete("/api/v1/models/keys/key_work000002")
                                .header("X-Session-Token", "test-session-token"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.deletedKeyId", is("key_work000002")))
                .andExpect(jsonPath("$.deletedSecretRef", is("llm.key.default.key_work000002")))
                .andExpect(jsonPath("$.config.active.defaultKeyId", is("key_personal01")))
                .andExpect(jsonPath("$.config.apiKeys", hasSize(1)));

        // 8. Activating Ollama (LOCAL) works without cloud consent and switches active provider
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

        // 9. Connectivity test delegates cleanly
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

        // 10. Delete provider config cleans up
        mockMvc.perform(
                        delete("/api/v1/models/config/ollama")
                                .header("X-Session-Token", "test-session-token"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.configuredProviders", hasSize(1)));

        // Spec 0008 core invariant: GET/PUT/POST/PATCH/DELETE config & key metadata NEVER invokes
        // OS Keychain!
        verifyNoInteractions(secretResolver);
    }
}
