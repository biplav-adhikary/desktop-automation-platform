package com.desktopautomation.orchestrator.workflow.persistence;

import com.desktopautomation.orchestrator.workflow.model.WorkflowPackage;
import java.time.Instant;
import java.util.List;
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

    /** Lists all shared built-in workflows plus any workflows owned by {@code profileId}. */
    public List<WorkflowPackage> findVisibleForProfile(String profileId) {
        return jdbc.sql(
                        """
                        SELECT manifest_json
                        FROM workflow_packages
                        WHERE owner_profile_id IS NULL OR owner_profile_id = :profileId
                        ORDER BY category ASC, id ASC, version DESC
                        """)
                .param("profileId", profileId)
                .query((rs, rowNum) -> parseManifest(rs.getString("manifest_json")))
                .list();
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

        return jdbc.sql(
                        """
                        SELECT manifest_json
                        FROM workflow_packages
                        WHERE id = :id
                          AND (owner_profile_id IS NULL OR owner_profile_id = :profileId)
                        ORDER BY loaded_at DESC, version DESC
                        LIMIT 1
                        """)
                .param("id", workflowId)
                .param("profileId", profileId)
                .query((rs, rowNum) -> parseManifest(rs.getString("manifest_json")))
                .optional();
    }

    private WorkflowPackage parseManifest(String json) {
        return objectMapper.readValue(json, WorkflowPackage.class);
    }
}
