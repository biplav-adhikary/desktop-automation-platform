package com.desktopautomation.orchestrator.platform.persistence;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.desktopautomation.orchestrator.execution.domain.ExecutionState;
import com.desktopautomation.orchestrator.execution.persistence.ExecutionRecord;
import com.desktopautomation.orchestrator.execution.persistence.ExecutionRepository;
import com.desktopautomation.orchestrator.platform.nativeclient.InvocationScope;
import com.desktopautomation.orchestrator.platform.profile.Profile;
import com.desktopautomation.orchestrator.platform.profile.ProfileRepository;
import java.nio.file.Path;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

@SpringBootTest
class SqliteSchemaAndTenancyTest {

    @TempDir static Path tempDir;

    @DynamicPropertySource
    static void configureFileBackedSqlite(DynamicPropertyRegistry registry) {
        registry.add(
                "orchestrator.persistence.db-path",
                () -> tempDir.resolve("schema-test.db").toAbsolutePath().toString());
    }

    @Autowired private JdbcClient jdbc;
    @Autowired private ProfileRepository profileRepository;
    @Autowired private ExecutionRepository executionRepository;

    @Test
    void enforcesWalForeignKeysBusyTimeoutAndSeededDefaultProfile() {
        String journalMode = jdbc.sql("PRAGMA journal_mode;").query(String.class).single();
        Integer foreignKeys = jdbc.sql("PRAGMA foreign_keys;").query(Integer.class).single();
        Integer busyTimeout = jdbc.sql("PRAGMA busy_timeout;").query(Integer.class).single();

        assertEquals("wal", journalMode.toLowerCase());
        assertEquals(1, foreignKeys);
        assertEquals(5000, busyTimeout);

        Profile defaultProfile =
                profileRepository.findById(ProfileRepository.DEFAULT_PROFILE_ID).orElseThrow();
        assertTrue(defaultProfile.isDefault());

        // Partial unique index idx_profiles_single_default prevents creating a second default
        // profile.
        Instant now = Instant.now();
        DataAccessException dupEx =
                assertThrows(
                        DataAccessException.class,
                        () ->
                                jdbc.sql(
                                                """
                                                INSERT INTO profiles (id, display_name, is_default, created_at, updated_at)
                                                VALUES ('dup-default', 'Duplicate', 1, :now, :now)
                                                """)
                                        .param("now", now.toString())
                                        .update());
        assertTrue(dupEx.getMessage().contains("SQLITE_CONSTRAINT_UNIQUE"));

        // Foreign key enforcement blocks referencing an unknown profile_id.
        ExecutionRecord orphan =
                new ExecutionRecord(
                        "exec_orphan",
                        "nonexistent-profile",
                        "folder-audit",
                        "1.0.0",
                        ExecutionState.QUEUED,
                        Map.of(),
                        InvocationScope.empty(),
                        false,
                        "list_entries",
                        Map.of(),
                        null,
                        null,
                        now,
                        now,
                        null);
        DataAccessException fkEx =
                assertThrows(DataAccessException.class, () -> executionRepository.insert(orphan));
        assertTrue(fkEx.getMessage().contains("SQLITE_CONSTRAINT_FOREIGNKEY"));
    }

    @Test
    void queryPlansUseDesignedCompositeAndPartialIndexes() {
        assertUsesIndex(
                """
                EXPLAIN QUERY PLAN
                SELECT * FROM executions
                WHERE profile_id = 'default'
                ORDER BY created_at DESC
                LIMIT 50
                """,
                "idx_executions_profile_created");

        assertUsesIndex(
                """
                EXPLAIN QUERY PLAN
                SELECT * FROM executions
                WHERE profile_id = 'default' AND state = 'PAUSED'
                ORDER BY created_at DESC
                LIMIT 50
                """,
                "idx_executions_profile_state_created");

        assertUsesIndex(
                """
                EXPLAIN QUERY PLAN
                SELECT * FROM executions
                WHERE state IN ('RUNNING', 'VALIDATING')
                ORDER BY updated_at ASC
                """,
                "idx_executions_active_recovery");

        assertUsesIndex(
                """
                EXPLAIN QUERY PLAN
                SELECT * FROM execution_events
                WHERE profile_id = 'default' AND execution_id = 'exec_1' AND sequence > 0
                ORDER BY sequence ASC
                """,
                "idx_execution_events_profile_exec_seq");

        assertUsesIndex(
                """
                EXPLAIN QUERY PLAN
                SELECT * FROM execution_approvals
                WHERE profile_id = 'default' AND status = 'PENDING'
                ORDER BY created_at ASC
                """,
                "idx_approvals_profile_pending");

        assertUsesIndex(
                """
                EXPLAIN QUERY PLAN
                SELECT * FROM action_journal
                WHERE profile_id = 'default'
                  AND execution_id = 'exec_1'
                  AND status = 'RECORDED'
                  AND reversibility IN ('REVERSIBLE', 'COMPENSATABLE')
                ORDER BY created_at DESC
                """,
                "idx_action_journal_compensatable");
    }

    private void assertUsesIndex(String explainSql, String expectedIndexName) {
        List<String> details =
                jdbc.sql(explainSql).query((rs, rowNum) -> rs.getString("detail")).list();
        String joined = String.join(" | ", details);
        assertTrue(
                joined.contains(expectedIndexName),
                "Expected query plan to use '" + expectedIndexName + "', got: " + joined);
    }
}
