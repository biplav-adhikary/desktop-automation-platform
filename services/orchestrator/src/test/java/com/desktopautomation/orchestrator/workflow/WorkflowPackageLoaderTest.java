package com.desktopautomation.orchestrator.workflow;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.desktopautomation.orchestrator.workflow.api.WorkflowSummaryResponse;
import com.desktopautomation.orchestrator.workflow.domain.WorkflowCatalogService;
import com.desktopautomation.orchestrator.workflow.domain.WorkflowPackageLoader;
import com.desktopautomation.orchestrator.workflow.domain.WorkflowValidator;
import com.desktopautomation.orchestrator.workflow.model.WorkflowPackage;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;

@SpringBootTest
class WorkflowPackageLoaderTest {

    @Autowired private WorkflowPackageLoader loader;
    @Autowired private WorkflowCatalogService catalogService;
    @Autowired private WorkflowValidator validator;

    @Test
    void loadsBuiltInFolderAuditWorkflowAndValidatesInputs() {
        WorkflowPackage pkg = catalogService.getWorkflow("default", "folder-audit", null);
        assertEquals("folder-audit", pkg.id());
        assertEquals("1.0.0", pkg.version());
        assertTrue(pkg.requiredCapabilities().contains("native.fs.list@1"));

        Map<String, Object> normalized =
                validator.validateAndNormalizeInputs(pkg, Map.of("targetDirectory", "/tmp/demo"));
        assertEquals("/tmp/demo", normalized.get("targetDirectory"));
        assertEquals(true, normalized.get("requireConfirmation"));

        assertThrows(
                IllegalArgumentException.class,
                () -> validator.validateAndNormalizeInputs(pkg, Map.of()));
        assertThrows(
                IllegalArgumentException.class,
                () ->
                        validator.validateAndNormalizeInputs(
                                pkg,
                                Map.of(
                                        "targetDirectory",
                                        "/tmp/demo",
                                        "requireConfirmation",
                                        "not-a-bool")));
    }

    @Test
    void rejectsMalformedWorkflowManifestsWithoutCrashingValidOnes(@TempDir Path dir)
            throws IOException {
        Path badCapabilityDir = dir.resolve("bad-cap");
        Files.createDirectories(badCapabilityDir);
        Files.writeString(
                badCapabilityDir.resolve("workflow.json"),
                """
                {
                  "schemaVersion": "1.0",
                  "id": "bad-cap",
                  "version": "1.0.0",
                  "name": "Bad Capability",
                  "executionMode": "DETERMINISTIC",
                  "connectivity": "OFFLINE_CAPABLE",
                  "reversibility": "REVERSIBLE",
                  "requiredCapabilities": [],
                  "steps": [
                    {
                      "id": "s1",
                      "type": "TOOL",
                      "capabilityId": "native.fs.list@1"
                    }
                  ]
                }
                """);

        Path danglingNextDir = dir.resolve("bad-next");
        Files.createDirectories(danglingNextDir);
        Files.writeString(
                danglingNextDir.resolve("workflow.json"),
                """
                {
                  "schemaVersion": "1.0",
                  "id": "bad-next",
                  "version": "not-semver",
                  "name": "Bad Next",
                  "executionMode": "DETERMINISTIC",
                  "connectivity": "OFFLINE_CAPABLE",
                  "reversibility": "REVERSIBLE",
                  "requiredCapabilities": [],
                  "steps": [
                    {
                      "id": "s1",
                      "type": "APPROVAL",
                      "prompt": "ok?",
                      "next": "missing_step"
                    }
                  ]
                }
                """);

        Path validDir = dir.resolve("valid-mini");
        Files.createDirectories(validDir);
        Files.writeString(
                validDir.resolve("workflow.json"),
                """
                {
                  "schemaVersion": "1.0",
                  "id": "valid-mini",
                  "version": "1.0.0",
                  "name": "Valid Mini",
                  "executionMode": "DETERMINISTIC",
                  "connectivity": "OFFLINE_CAPABLE",
                  "reversibility": "REVERSIBLE",
                  "requiredCapabilities": [],
                  "steps": [
                    {
                      "id": "s1",
                      "type": "APPROVAL",
                      "prompt": "Confirm?"
                    }
                  ]
                }
                """);

        int loaded = loader.loadFromDirectory(dir, null);
        assertEquals(1, loaded);

        List<WorkflowSummaryResponse> list = catalogService.listWorkflows("default");
        assertTrue(list.stream().anyMatch(w -> w.id().equals("valid-mini")));
        assertFalse(list.stream().anyMatch(w -> w.id().equals("bad-cap")));
        assertFalse(list.stream().anyMatch(w -> w.id().equals("bad-next")));
    }
}
