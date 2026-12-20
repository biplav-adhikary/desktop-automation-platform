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
        assertEquals("2.0.0", pkg.version());
        assertTrue(pkg.requiredCapabilities().contains("native.fs.scan@1"));
        assertTrue(pkg.requiredCapabilities().contains("compute.folder_audit.analyze@1"));

        Map<String, Object> normalized =
                validator.validateAndNormalizeInputs(pkg, Map.of("targetDirectory", "/tmp/demo"));
        assertEquals("/tmp/demo", normalized.get("targetDirectory"));
        assertEquals(true, normalized.get("includeSubfolders"));
        assertEquals("90", normalized.get("staleThresholdDays"));
        assertEquals(false, normalized.get("includeAiInsights"));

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
                                        "includeAiInsights",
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

    @Test
    void deduplicatesMultipleVersionsOfSameWorkflowToLatestSemVer(@TempDir Path dir)
            throws IOException {
        Path v1Dir = dir.resolve("versioned-v1");
        Files.createDirectories(v1Dir);
        Files.writeString(
                v1Dir.resolve("workflow.json"),
                """
                {
                  "schemaVersion": "1.0",
                  "id": "versioned-demo",
                  "version": "1.0.0",
                  "name": "Versioned Demo v1",
                  "executionMode": "DETERMINISTIC",
                  "connectivity": "OFFLINE_CAPABLE",
                  "reversibility": "REVERSIBLE",
                  "requiredCapabilities": [],
                  "steps": [
                    { "id": "s1", "type": "APPROVAL", "prompt": "v1?" }
                  ]
                }
                """);

        Path v2Dir = dir.resolve("versioned-v2");
        Files.createDirectories(v2Dir);
        Files.writeString(
                v2Dir.resolve("workflow.json"),
                """
                {
                  "schemaVersion": "1.0",
                  "id": "versioned-demo",
                  "version": "2.0.0",
                  "name": "Versioned Demo v2",
                  "executionMode": "AI_POWERED",
                  "connectivity": "EITHER",
                  "reversibility": "REVERSIBLE",
                  "requiredCapabilities": [],
                  "steps": [
                    { "id": "s1", "type": "APPROVAL", "prompt": "v2?" }
                  ]
                }
                """);

        assertEquals(2, loader.loadFromDirectory(dir, null));

        List<WorkflowSummaryResponse> matching =
                catalogService.listWorkflows("default").stream()
                        .filter(w -> w.id().equals("versioned-demo"))
                        .toList();
        assertEquals(1, matching.size());
        assertEquals("2.0.0", matching.getFirst().version());
        assertEquals("AI_POWERED", matching.getFirst().executionMode().name());
    }

    @Test
    void prunesRemovedBuiltInWorkflowsWhenSyncingDirectory(@TempDir Path dir) throws IOException {
        Path keepDir = dir.resolve("keep-wf");
        Path removedDir = dir.resolve("removed-wf");
        Files.createDirectories(keepDir);
        Files.createDirectories(removedDir);

        Files.writeString(
                keepDir.resolve("workflow.json"),
                """
                {
                  "schemaVersion": "1.0",
                  "id": "keep-wf",
                  "version": "1.0.0",
                  "name": "Keep Workflow",
                  "executionMode": "DETERMINISTIC",
                  "connectivity": "OFFLINE_CAPABLE",
                  "reversibility": "REVERSIBLE",
                  "requiredCapabilities": [],
                  "steps": [
                    { "id": "s1", "type": "APPROVAL", "prompt": "ok?" }
                  ]
                }
                """);
        Files.writeString(
                removedDir.resolve("workflow.json"),
                """
                {
                  "schemaVersion": "1.0",
                  "id": "removed-wf",
                  "version": "1.0.0",
                  "name": "Removed Workflow",
                  "executionMode": "DETERMINISTIC",
                  "connectivity": "OFFLINE_CAPABLE",
                  "reversibility": "REVERSIBLE",
                  "requiredCapabilities": [],
                  "steps": [
                    { "id": "s1", "type": "APPROVAL", "prompt": "old?" }
                  ]
                }
                """);

        assertEquals(2, loader.syncFromDirectory(dir, null, false));
        assertTrue(
                catalogService.listWorkflows("default").stream()
                        .anyMatch(w -> w.id().equals("removed-wf")));

        Files.delete(removedDir.resolve("workflow.json"));
        Files.delete(removedDir);

        assertEquals(1, loader.syncFromDirectory(dir, null, true));
        List<WorkflowSummaryResponse> synced = catalogService.listWorkflows("default");
        assertTrue(synced.stream().anyMatch(w -> w.id().equals("keep-wf")));
        assertFalse(synced.stream().anyMatch(w -> w.id().equals("removed-wf")));

        // Restore built-in repo workflows in the shared Spring test database.
        loader.loadAllFromConfiguredDirectory();
    }
}
