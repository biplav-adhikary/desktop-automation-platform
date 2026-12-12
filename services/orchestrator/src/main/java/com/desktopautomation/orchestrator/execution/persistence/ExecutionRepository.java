package com.desktopautomation.orchestrator.execution.persistence;

import com.desktopautomation.orchestrator.execution.domain.ExecutionState;
import com.desktopautomation.orchestrator.platform.nativeclient.InvocationScope;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.ObjectMapper;

/** Tenant-scoped SQLite repository for durable workflow executions and checkpoints. */
@Repository
public class ExecutionRepository {

    private static final TypeReference<Map<String, Object>> MAP_TYPE = new TypeReference<>() {};

    private final JdbcClient jdbc;
    private final ObjectMapper objectMapper;

    public ExecutionRepository(JdbcClient jdbc, ObjectMapper objectMapper) {
        this.jdbc = jdbc;
        this.objectMapper = objectMapper;
    }

    public void insert(ExecutionRecord record) {
        jdbc.sql(
                        """
                        INSERT INTO executions (
                            id, profile_id, workflow_id, workflow_version, state,
                            inputs_json, scope_json, allow_visual_control, current_step_id,
                            checkpoint_json, summary_json, error_json,
                            created_at, updated_at, completed_at
                        ) VALUES (
                            :id, :profileId, :workflowId, :workflowVersion, :state,
                            :inputsJson, :scopeJson, :allowVisualControl, :currentStepId,
                            :checkpointJson, :summaryJson, :errorJson,
                            :createdAt, :updatedAt, :completedAt
                        )
                        """)
                .param("id", record.id())
                .param("profileId", record.profileId())
                .param("workflowId", record.workflowId())
                .param("workflowVersion", record.workflowVersion())
                .param("state", record.state().name())
                .param("inputsJson", toJson(record.inputs()))
                .param("scopeJson", toJson(record.scope()))
                .param("allowVisualControl", record.allowVisualControl() ? 1 : 0)
                .param("currentStepId", record.currentStepId())
                .param("checkpointJson", toJson(record.checkpoint()))
                .param("summaryJson", toNullableJson(record.summary()))
                .param("errorJson", toNullableJson(record.error()))
                .param("createdAt", record.createdAt().toString())
                .param("updatedAt", record.updatedAt().toString())
                .param(
                        "completedAt",
                        record.completedAt() == null ? null : record.completedAt().toString())
                .update();
    }

    public void updateStateAndCheckpoint(
            String profileId,
            String executionId,
            ExecutionState state,
            String currentStepId,
            Map<String, Object> inputs,
            InvocationScope scope,
            Map<String, Object> checkpoint,
            Map<String, Object> summary,
            Map<String, Object> error,
            Instant completedAt) {
        Instant now = Instant.now();
        jdbc.sql(
                        """
                        UPDATE executions
                        SET state = :state,
                            current_step_id = :currentStepId,
                            inputs_json = :inputsJson,
                            scope_json = :scopeJson,
                            checkpoint_json = :checkpointJson,
                            summary_json = :summaryJson,
                            error_json = :errorJson,
                            updated_at = :updatedAt,
                            completed_at = :completedAt
                        WHERE id = :id AND profile_id = :profileId
                        """)
                .param("state", state.name())
                .param("currentStepId", currentStepId)
                .param("inputsJson", toJson(inputs))
                .param("scopeJson", toJson(scope))
                .param("checkpointJson", toJson(checkpoint))
                .param("summaryJson", toNullableJson(summary))
                .param("errorJson", toNullableJson(error))
                .param("updatedAt", now.toString())
                .param("completedAt", completedAt == null ? null : completedAt.toString())
                .param("id", executionId)
                .param("profileId", profileId)
                .update();
    }

    public Optional<ExecutionRecord> findById(String profileId, String executionId) {
        return jdbc.sql(
                        """
                        SELECT * FROM executions
                        WHERE id = :id AND profile_id = :profileId
                        """)
                .param("id", executionId)
                .param("profileId", profileId)
                .query(this::mapRow)
                .optional();
    }

    public List<ExecutionRecord> list(
            String profileId, ExecutionState state, String workflowId, int limit) {
        int safeLimit = Math.clamp(limit, 1, 200);
        if (state != null && workflowId != null && !workflowId.isBlank()) {
            return jdbc.sql(
                            """
                            SELECT * FROM executions
                            WHERE profile_id = :profileId
                              AND state = :state
                              AND workflow_id = :workflowId
                            ORDER BY created_at DESC
                            LIMIT :limit
                            """)
                    .param("profileId", profileId)
                    .param("state", state.name())
                    .param("workflowId", workflowId)
                    .param("limit", safeLimit)
                    .query(this::mapRow)
                    .list();
        }
        if (state != null) {
            return jdbc.sql(
                            """
                            SELECT * FROM executions
                            WHERE profile_id = :profileId AND state = :state
                            ORDER BY created_at DESC
                            LIMIT :limit
                            """)
                    .param("profileId", profileId)
                    .param("state", state.name())
                    .param("limit", safeLimit)
                    .query(this::mapRow)
                    .list();
        }
        if (workflowId != null && !workflowId.isBlank()) {
            return jdbc.sql(
                            """
                            SELECT * FROM executions
                            WHERE profile_id = :profileId AND workflow_id = :workflowId
                            ORDER BY created_at DESC
                            LIMIT :limit
                            """)
                    .param("profileId", profileId)
                    .param("workflowId", workflowId)
                    .param("limit", safeLimit)
                    .query(this::mapRow)
                    .list();
        }
        return jdbc.sql(
                        """
                        SELECT * FROM executions
                        WHERE profile_id = :profileId
                        ORDER BY created_at DESC
                        LIMIT :limit
                        """)
                .param("profileId", profileId)
                .param("limit", safeLimit)
                .query(this::mapRow)
                .list();
    }

    /** Uses partial index {@code idx_executions_active_recovery} for startup crash recovery. */
    public List<ExecutionRecord> findInterruptedExecutions() {
        return jdbc.sql(
                        """
                        SELECT * FROM executions
                        WHERE state IN ('RUNNING', 'VALIDATING')
                        ORDER BY updated_at ASC
                        """)
                .query(this::mapRow)
                .list();
    }

    private ExecutionRecord mapRow(ResultSet rs, int rowNum) throws SQLException {
        String completedRaw = rs.getString("completed_at");
        return new ExecutionRecord(
                rs.getString("id"),
                rs.getString("profile_id"),
                rs.getString("workflow_id"),
                rs.getString("workflow_version"),
                ExecutionState.valueOf(rs.getString("state")),
                parseMap(rs.getString("inputs_json")),
                objectMapper.readValue(rs.getString("scope_json"), InvocationScope.class),
                rs.getInt("allow_visual_control") == 1,
                rs.getString("current_step_id"),
                parseMap(rs.getString("checkpoint_json")),
                parseNullableMap(rs.getString("summary_json")),
                parseNullableMap(rs.getString("error_json")),
                Instant.parse(rs.getString("created_at")),
                Instant.parse(rs.getString("updated_at")),
                completedRaw == null ? null : Instant.parse(completedRaw));
    }

    private String toJson(Object value) {
        return objectMapper.writeValueAsString(value == null ? Map.of() : value);
    }

    private String toNullableJson(Object value) {
        return value == null ? null : objectMapper.writeValueAsString(value);
    }

    private Map<String, Object> parseMap(String json) {
        return json == null || json.isBlank() ? Map.of() : objectMapper.readValue(json, MAP_TYPE);
    }

    private Map<String, Object> parseNullableMap(String json) {
        return json == null || json.isBlank() ? null : objectMapper.readValue(json, MAP_TYPE);
    }
}
