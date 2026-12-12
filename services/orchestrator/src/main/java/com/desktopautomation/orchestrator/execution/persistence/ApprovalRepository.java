package com.desktopautomation.orchestrator.execution.persistence;

import com.desktopautomation.orchestrator.execution.domain.ApprovalStatus;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.ObjectMapper;

/** Tenant-scoped SQLite repository for explicit user approval gates. */
@Repository
public class ApprovalRepository {

    private static final TypeReference<Map<String, Object>> MAP_TYPE = new TypeReference<>() {};

    private final JdbcClient jdbc;
    private final ObjectMapper objectMapper;

    public ApprovalRepository(JdbcClient jdbc, ObjectMapper objectMapper) {
        this.jdbc = jdbc;
        this.objectMapper = objectMapper;
    }

    public ExecutionApprovalRecord createPending(
            String profileId,
            String executionId,
            String stepId,
            String prompt,
            Map<String, Object> impact) {
        String id = "appr_" + UUID.randomUUID().toString().replace("-", "");
        Instant now = Instant.now();
        Map<String, Object> safeImpact = impact == null ? Map.of() : Map.copyOf(impact);
        jdbc.sql(
                        """
                        INSERT INTO execution_approvals (
                            id, profile_id, execution_id, step_id, status,
                            prompt, impact_json, decision_note, created_at, decided_at
                        ) VALUES (
                            :id, :profileId, :executionId, :stepId, :status,
                            :prompt, :impactJson, NULL, :createdAt, NULL
                        )
                        """)
                .param("id", id)
                .param("profileId", profileId)
                .param("executionId", executionId)
                .param("stepId", stepId)
                .param("status", ApprovalStatus.PENDING.name())
                .param("prompt", prompt)
                .param("impactJson", objectMapper.writeValueAsString(safeImpact))
                .param("createdAt", now.toString())
                .update();

        return new ExecutionApprovalRecord(
                id,
                profileId,
                executionId,
                stepId,
                ApprovalStatus.PENDING,
                prompt,
                safeImpact,
                null,
                now,
                null);
    }

    public Optional<ExecutionApprovalRecord> findById(
            String profileId, String executionId, String approvalId) {
        return jdbc.sql(
                        """
                        SELECT * FROM execution_approvals
                        WHERE id = :id AND profile_id = :profileId AND execution_id = :executionId
                        """)
                .param("id", approvalId)
                .param("profileId", profileId)
                .param("executionId", executionId)
                .query(this::mapRow)
                .optional();
    }

    public Optional<ExecutionApprovalRecord> findPendingByExecution(
            String profileId, String executionId) {
        return jdbc.sql(
                        """
                        SELECT * FROM execution_approvals
                        WHERE profile_id = :profileId
                          AND execution_id = :executionId
                          AND status = 'PENDING'
                        ORDER BY created_at DESC
                        LIMIT 1
                        """)
                .param("profileId", profileId)
                .param("executionId", executionId)
                .query(this::mapRow)
                .optional();
    }

    /** Uses partial index {@code idx_approvals_profile_pending}. */
    public List<ExecutionApprovalRecord> listPendingForProfile(String profileId) {
        return jdbc.sql(
                        """
                        SELECT * FROM execution_approvals
                        WHERE profile_id = :profileId AND status = 'PENDING'
                        ORDER BY created_at ASC
                        """)
                .param("profileId", profileId)
                .query(this::mapRow)
                .list();
    }

    public void decide(String profileId, String approvalId, ApprovalStatus status, String note) {
        jdbc.sql(
                        """
                        UPDATE execution_approvals
                        SET status = :status, decision_note = :note, decided_at = :decidedAt
                        WHERE id = :id AND profile_id = :profileId
                        """)
                .param("status", status.name())
                .param("note", note)
                .param("decidedAt", Instant.now().toString())
                .param("id", approvalId)
                .param("profileId", profileId)
                .update();
    }

    public void updatePendingImpact(
            String profileId, String approvalId, Map<String, Object> updatedImpact) {
        Map<String, Object> safeImpact = updatedImpact == null ? Map.of() : updatedImpact;
        jdbc.sql(
                        """
                        UPDATE execution_approvals
                        SET impact_json = :impactJson
                        WHERE id = :id AND profile_id = :profileId AND status = 'PENDING'
                        """)
                .param("impactJson", objectMapper.writeValueAsString(safeImpact))
                .param("id", approvalId)
                .param("profileId", profileId)
                .update();
    }

    private ExecutionApprovalRecord mapRow(ResultSet rs, int rowNum) throws SQLException {
        String decidedRaw = rs.getString("decided_at");
        return new ExecutionApprovalRecord(
                rs.getString("id"),
                rs.getString("profile_id"),
                rs.getString("execution_id"),
                rs.getString("step_id"),
                ApprovalStatus.valueOf(rs.getString("status")),
                rs.getString("prompt"),
                objectMapper.readValue(rs.getString("impact_json"), MAP_TYPE),
                rs.getString("decision_note"),
                Instant.parse(rs.getString("created_at")),
                decidedRaw == null ? null : Instant.parse(decidedRaw));
    }
}
