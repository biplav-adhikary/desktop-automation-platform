package com.desktopautomation.orchestrator.execution.persistence;

import com.desktopautomation.orchestrator.execution.domain.ExecutionState;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.jdbc.support.KeyHolder;
import org.springframework.stereotype.Repository;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.ObjectMapper;

/** Tenant-scoped SQLite repository for append-only ordered execution events. */
@Repository
public class ExecutionEventRepository {

    private static final TypeReference<Map<String, Object>> MAP_TYPE = new TypeReference<>() {};

    private final JdbcClient jdbc;
    private final ObjectMapper objectMapper;

    public ExecutionEventRepository(JdbcClient jdbc, ObjectMapper objectMapper) {
        this.jdbc = jdbc;
        this.objectMapper = objectMapper;
    }

    public ExecutionEventRecord append(
            String profileId,
            String executionId,
            ExecutionState state,
            String type,
            String message,
            String stepId,
            Map<String, Object> payload) {
        Instant now = Instant.now();
        Map<String, Object> safePayload = payload == null ? Map.of() : Map.copyOf(payload);
        KeyHolder keyHolder = new GeneratedKeyHolder();
        jdbc.sql(
                        """
                        INSERT INTO execution_events (
                            profile_id, execution_id, state, type, message, step_id, payload_json, created_at
                        ) VALUES (
                            :profileId, :executionId, :state, :type, :message, :stepId, :payloadJson, :createdAt
                        )
                        """)
                .param("profileId", profileId)
                .param("executionId", executionId)
                .param("state", state.name())
                .param("type", type)
                .param("message", message)
                .param("stepId", stepId)
                .param("payloadJson", objectMapper.writeValueAsString(safePayload))
                .param("createdAt", now.toString())
                .update(keyHolder);

        Number generated = keyHolder.getKey();
        long sequence = generated == null ? 0L : generated.longValue();
        return new ExecutionEventRecord(
                sequence, profileId, executionId, state, type, message, stepId, safePayload, now);
    }

    /** Uses composite index {@code idx_execution_events_profile_exec_seq} for cursor replay. */
    public List<ExecutionEventRecord> listAfterSequence(
            String profileId, String executionId, long afterSequence) {
        return jdbc.sql(
                        """
                        SELECT sequence, profile_id, execution_id, state, type, message,
                               step_id, payload_json, created_at
                        FROM execution_events
                        WHERE profile_id = :profileId
                          AND execution_id = :executionId
                          AND sequence > :afterSequence
                        ORDER BY sequence ASC
                        """)
                .param("profileId", profileId)
                .param("executionId", executionId)
                .param("afterSequence", afterSequence)
                .query(this::mapRow)
                .list();
    }

    private ExecutionEventRecord mapRow(ResultSet rs, int rowNum) throws SQLException {
        return new ExecutionEventRecord(
                rs.getLong("sequence"),
                rs.getString("profile_id"),
                rs.getString("execution_id"),
                ExecutionState.valueOf(rs.getString("state")),
                rs.getString("type"),
                rs.getString("message"),
                rs.getString("step_id"),
                objectMapper.readValue(rs.getString("payload_json"), MAP_TYPE),
                Instant.parse(rs.getString("created_at")));
    }
}
