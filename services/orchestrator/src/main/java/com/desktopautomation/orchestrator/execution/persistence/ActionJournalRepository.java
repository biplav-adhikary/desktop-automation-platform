package com.desktopautomation.orchestrator.execution.persistence;

import com.desktopautomation.orchestrator.execution.domain.JournalEntryStatus;
import com.desktopautomation.orchestrator.platform.nativeclient.EffectClass;
import com.desktopautomation.orchestrator.workflow.model.ReversibilityClass;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.ObjectMapper;

/** Tenant-scoped SQLite repository for execution action journaling and undo metadata. */
@Repository
public class ActionJournalRepository {

    private static final TypeReference<Map<String, Object>> MAP_TYPE = new TypeReference<>() {};

    private final JdbcClient jdbc;
    private final ObjectMapper objectMapper;

    public ActionJournalRepository(JdbcClient jdbc, ObjectMapper objectMapper) {
        this.jdbc = jdbc;
        this.objectMapper = objectMapper;
    }

    public ActionJournalRecord record(
            String profileId,
            String executionId,
            String stepId,
            String capabilityId,
            EffectClass effectClass,
            ReversibilityClass reversibility,
            Map<String, Object> requestSummary,
            Map<String, Object> evidence,
            Map<String, Object> compensation) {
        return insertWithStatus(
                profileId,
                executionId,
                stepId,
                capabilityId,
                effectClass,
                reversibility,
                requestSummary,
                evidence,
                compensation,
                JournalEntryStatus.RECORDED);
    }

    /** Write-Ahead intent record inserted before mutating the filesystem. */
    public ActionJournalRecord recordPlanned(
            String profileId,
            String executionId,
            String stepId,
            String capabilityId,
            EffectClass effectClass,
            ReversibilityClass reversibility,
            Map<String, Object> requestSummary,
            Map<String, Object> compensation) {
        return insertWithStatus(
                profileId,
                executionId,
                stepId,
                capabilityId,
                effectClass,
                reversibility,
                requestSummary,
                null,
                compensation,
                JournalEntryStatus.PLANNED);
    }

    public void markRecorded(
            String profileId,
            String journalId,
            Map<String, Object> evidence,
            Map<String, Object> compensation) {
        jdbc.sql(
                        """
                        UPDATE action_journal
                        SET status = :status,
                            evidence_json = :evidenceJson,
                            compensation_json = :compensationJson
                        WHERE id = :id AND profile_id = :profileId
                        """)
                .param("status", JournalEntryStatus.RECORDED.name())
                .param(
                        "evidenceJson",
                        evidence == null ? null : objectMapper.writeValueAsString(evidence))
                .param(
                        "compensationJson",
                        compensation == null ? null : objectMapper.writeValueAsString(compensation))
                .param("id", journalId)
                .param("profileId", profileId)
                .update();
    }

    public void updateStatus(
            String profileId,
            String journalId,
            JournalEntryStatus status,
            Map<String, Object> evidence) {
        jdbc.sql(
                        """
                        UPDATE action_journal
                        SET status = :status,
                            evidence_json = :evidenceJson
                        WHERE id = :id AND profile_id = :profileId
                        """)
                .param("status", status.name())
                .param(
                        "evidenceJson",
                        evidence == null ? null : objectMapper.writeValueAsString(evidence))
                .param("id", journalId)
                .param("profileId", profileId)
                .update();
    }

    public List<ActionJournalRecord> listByExecution(String profileId, String executionId) {
        return jdbc.sql(
                        """
                        SELECT * FROM action_journal
                        WHERE profile_id = :profileId AND execution_id = :executionId
                        ORDER BY created_at ASC
                        """)
                .param("profileId", profileId)
                .param("executionId", executionId)
                .query(this::mapRow)
                .list();
    }

    /** Uses partial index {@code idx_action_journal_compensatable}. */
    public List<ActionJournalRecord> listCompensatable(String profileId, String executionId) {
        return jdbc.sql(
                        """
                        SELECT * FROM action_journal
                        WHERE profile_id = :profileId
                          AND execution_id = :executionId
                          AND status = 'RECORDED'
                          AND reversibility IN ('REVERSIBLE', 'COMPENSATABLE')
                        ORDER BY created_at DESC
                        """)
                .param("profileId", profileId)
                .param("executionId", executionId)
                .query(this::mapRow)
                .list();
    }

    private ActionJournalRecord insertWithStatus(
            String profileId,
            String executionId,
            String stepId,
            String capabilityId,
            EffectClass effectClass,
            ReversibilityClass reversibility,
            Map<String, Object> requestSummary,
            Map<String, Object> evidence,
            Map<String, Object> compensation,
            JournalEntryStatus status) {
        String id = "jrnl_" + UUID.randomUUID().toString().replace("-", "");
        Instant now = Instant.now();
        Map<String, Object> safeReq =
                requestSummary == null ? Map.of() : Map.copyOf(requestSummary);
        jdbc.sql(
                        """
                        INSERT INTO action_journal (
                            id, profile_id, execution_id, step_id, capability_id,
                            effect_class, reversibility, request_summary_json,
                            evidence_json, compensation_json, status, created_at
                        ) VALUES (
                            :id, :profileId, :executionId, :stepId, :capabilityId,
                            :effectClass, :reversibility, :requestSummaryJson,
                            :evidenceJson, :compensationJson, :status, :createdAt
                        )
                        """)
                .param("id", id)
                .param("profileId", profileId)
                .param("executionId", executionId)
                .param("stepId", stepId)
                .param("capabilityId", capabilityId)
                .param("effectClass", effectClass.name())
                .param("reversibility", reversibility.name())
                .param("requestSummaryJson", objectMapper.writeValueAsString(safeReq))
                .param(
                        "evidenceJson",
                        evidence == null ? null : objectMapper.writeValueAsString(evidence))
                .param(
                        "compensationJson",
                        compensation == null ? null : objectMapper.writeValueAsString(compensation))
                .param("status", status.name())
                .param("createdAt", now.toString())
                .update();

        return new ActionJournalRecord(
                id,
                profileId,
                executionId,
                stepId,
                capabilityId,
                effectClass,
                reversibility,
                safeReq,
                evidence,
                compensation,
                status,
                now);
    }

    private ActionJournalRecord mapRow(ResultSet rs, int rowNum) throws SQLException {
        String evRaw = rs.getString("evidence_json");
        String compRaw = rs.getString("compensation_json");
        return new ActionJournalRecord(
                rs.getString("id"),
                rs.getString("profile_id"),
                rs.getString("execution_id"),
                rs.getString("step_id"),
                rs.getString("capability_id"),
                EffectClass.valueOf(rs.getString("effect_class")),
                ReversibilityClass.valueOf(rs.getString("reversibility")),
                objectMapper.readValue(rs.getString("request_summary_json"), MAP_TYPE),
                evRaw == null ? null : objectMapper.readValue(evRaw, MAP_TYPE),
                compRaw == null ? null : objectMapper.readValue(compRaw, MAP_TYPE),
                JournalEntryStatus.valueOf(rs.getString("status")),
                Instant.parse(rs.getString("created_at")));
    }
}
