package com.desktopautomation.orchestrator.workflow.persistence;

import com.desktopautomation.orchestrator.workflow.model.WorkflowPackage;
import java.time.Instant;
import java.util.Collection;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;
import tools.jackson.databind.ObjectMapper;

/** SQLite repository indexing validated workflow packages with optional profile ownership. */
@Repository
public class WorkflowRepository {

    private final JdbcClient jdbc;
    private final ObjectMapper objectMapper;

    public WorkflowRepository(JdbcClient jdbc, ObjectMapper objectMapper) {
        this.jdbc = jdbc;
        this.objectMapper = objectMapper;
    }

    public void upsert(
            WorkflowPackage pkg,
            String ownerProfileId,
            String manifestJson,
            String checksum,
            String sourcePath) {
        String now = Instant.now().toString();
        jdbc.sql(
                        """
                        INSERT INTO workflow_packages (
                            id, version, owner_profile_id, name, description, category,
                            execution_mode, connectivity, reversibility, manifest_json,
                            checksum, source_path, loaded_at
                        ) VALUES (
                            :id, :version, :ownerProfileId, :name, :description, :category,
                            :executionMode, :connectivity, :reversibility, :manifestJson,
                            :checksum, :sourcePath, :loadedAt
                        )
                        ON CONFLICT (id, version) DO UPDATE SET
                            owner_profile_id = excluded.owner_profile_id,
                            name = excluded.name,
                            description = excluded.description,
                            category = excluded.category,
                            execution_mode = excluded.execution_mode,
                            connectivity = excluded.connectivity,
                            reversibility = excluded.reversibility,
                            manifest_json = excluded.manifest_json,
                            checksum = excluded.checksum,
                            source_path = excluded.source_path,
                            loaded_at = excluded.loaded_at
                        """)
                .param("id", pkg.id())
                .param("version", pkg.version())
                .param("ownerProfileId", ownerProfileId)
                .param("name", pkg.name())
                .param("description", pkg.description() == null ? "" : pkg.description())
                .param("category", pkg.category() == null ? "general" : pkg.category())
                .param("executionMode", pkg.executionMode().name())
                .param("connectivity", pkg.connectivity().name())
                .param("reversibility", pkg.reversibility().name())
                .param("manifestJson", manifestJson)
                .param("checksum", checksum)
                .param("sourcePath", sourcePath)
                .param("loadedAt", now)
                .update();
    }

    /**
     * Lists the latest semantic version of each shared built-in workflow plus any workflows owned
     * by {@code profileId}. Older versions remain queryable by explicit version for historical
     * execution replay.
     */
    public List<WorkflowPackage> findVisibleForProfile(String profileId) {
        List<WorkflowPackage> all =
                jdbc.sql(
                                """
                                SELECT manifest_json
                                FROM workflow_packages
                                WHERE owner_profile_id IS NULL OR owner_profile_id = :profileId
                                ORDER BY loaded_at DESC, version DESC
                                """)
                        .param("profileId", profileId)
                        .query((rs, rowNum) -> parseManifest(rs.getString("manifest_json")))
                        .list();

        Map<String, WorkflowPackage> latestById = new LinkedHashMap<>();
        for (WorkflowPackage pkg : all) {
            WorkflowPackage existing = latestById.get(pkg.id());
            if (existing == null || compareSemVer(pkg.version(), existing.version()) > 0) {
                latestById.put(pkg.id(), pkg);
            }
        }

        return latestById.values().stream()
                .sorted(
                        Comparator.comparing((WorkflowPackage p) ->
                                        p.category() == null ? "general" : p.category())
                                .thenComparing(WorkflowPackage::id))
                .toList();
    }

    public Optional<WorkflowPackage> findByIdForProfile(
            String profileId, String workflowId, String version) {
        if (version != null && !version.isBlank()) {
            return jdbc.sql(
                            """
                            SELECT manifest_json
                            FROM workflow_packages
                            WHERE id = :id
                              AND version = :version
                              AND (owner_profile_id IS NULL OR owner_profile_id = :profileId)
                            """)
                    .param("id", workflowId)
                    .param("version", version)
                    .param("profileId", profileId)
                    .query((rs, rowNum) -> parseManifest(rs.getString("manifest_json")))
                    .optional();
        }

        List<WorkflowPackage> versions =
                jdbc.sql(
                                """
                                SELECT manifest_json
                                FROM workflow_packages
                                WHERE id = :id
                                  AND (owner_profile_id IS NULL OR owner_profile_id = :profileId)
                                ORDER BY loaded_at DESC, version DESC
                                """)
                        .param("id", workflowId)
                        .param("profileId", profileId)
                        .query((rs, rowNum) -> parseManifest(rs.getString("manifest_json")))
                        .list();
        return versions.stream().max((a, b) -> compareSemVer(a.version(), b.version()));
    }

    /**
     * Deletes shared built-in workflow rows ({@code owner_profile_id IS NULL}) whose IDs are no
     * longer present in {@code activeWorkflowIds}. Execution history rows are unaffected.
     */
    public int deleteBuiltInWorkflowsNotIn(Collection<String> activeWorkflowIds) {
        if (activeWorkflowIds == null || activeWorkflowIds.isEmpty()) {
            return 0;
        }
        List<String> ids = activeWorkflowIds.stream().distinct().toList();
        return jdbc.sql(
                        """
                        DELETE FROM workflow_packages
                        WHERE owner_profile_id IS NULL
                          AND id NOT IN (:ids)
                        """)
                .param("ids", ids)
                .update();
    }

    static int compareSemVer(String a, String b) {
        int[] pa = parseSemVerParts(a);
        int[] pb = parseSemVerParts(b);
        for (int i = 0; i < 3; i++) {
            if (pa[i] != pb[i]) {
                return Integer.compare(pa[i], pb[i]);
            }
        }
        return (a == null ? "" : a).compareTo(b == null ? "" : b);
    }

    private static int[] parseSemVerParts(String version) {
        int[] parts = new int[3];
        if (version == null || version.isBlank()) {
            return parts;
        }
        String core = version.split("-", 2)[0];
        String[] tokens = core.split("\\.");
        for (int i = 0; i < Math.min(3, tokens.length); i++) {
            try {
                parts[i] = Integer.parseInt(tokens[i].trim());
            } catch (NumberFormatException ignored) {
                parts[i] = 0;
            }
        }
        return parts;
    }

    private WorkflowPackage parseManifest(String json) {
        return objectMapper.readValue(json, WorkflowPackage.class);
    }
}
