package com.desktopautomation.orchestrator.llm.persistence;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/** SQLite repository for profile-scoped {@code model_api_keys} metadata rows (zero secrets). */
@Repository
public class ModelApiKeyRepository {

    private final JdbcClient jdbcClient;

    public ModelApiKeyRepository(JdbcClient jdbcClient) {
        this.jdbcClient = jdbcClient;
    }

    public List<ModelApiKeyRecord> findAllByProfile(String profileId) {
        return jdbcClient
                .sql(
                        """
                        SELECT id, profile_id, provider_id, label, secret_ref, key_hint,
                               is_default, created_at, updated_at
                        FROM model_api_keys
                        WHERE profile_id = :profileId
                        ORDER BY provider_id ASC, is_default DESC, updated_at DESC
                        """)
                .param("profileId", profileId)
                .query(this::mapRow)
                .list();
    }

    public List<ModelApiKeyRecord> findByProfileAndProvider(String profileId, String providerId) {
        return jdbcClient
                .sql(
                        """
                        SELECT id, profile_id, provider_id, label, secret_ref, key_hint,
                               is_default, created_at, updated_at
                        FROM model_api_keys
                        WHERE profile_id = :profileId AND provider_id = :providerId
                        ORDER BY is_default DESC, updated_at DESC
                        """)
                .param("profileId", profileId)
                .param("providerId", providerId)
                .query(this::mapRow)
                .list();
    }

    public Optional<ModelApiKeyRecord> findDefaultByProfileAndProvider(
            String profileId, String providerId) {
        return jdbcClient
                .sql(
                        """
                        SELECT id, profile_id, provider_id, label, secret_ref, key_hint,
                               is_default, created_at, updated_at
                        FROM model_api_keys
                        WHERE profile_id = :profileId AND provider_id = :providerId AND is_default = 1
                        LIMIT 1
                        """)
                .param("profileId", profileId)
                .param("providerId", providerId)
                .query(this::mapRow)
                .optional();
    }

    public Optional<ModelApiKeyRecord> findByProfileAndId(String profileId, String id) {
        return jdbcClient
                .sql(
                        """
                        SELECT id, profile_id, provider_id, label, secret_ref, key_hint,
                               is_default, created_at, updated_at
                        FROM model_api_keys
                        WHERE profile_id = :profileId AND id = :id
                        """)
                .param("profileId", profileId)
                .param("id", id)
                .query(this::mapRow)
                .optional();
    }

    public void insert(ModelApiKeyRecord record) {
        jdbcClient
                .sql(
                        """
                        INSERT INTO model_api_keys (
                            id, profile_id, provider_id, label, secret_ref, key_hint,
                            is_default, created_at, updated_at
                        ) VALUES (
                            :id, :profileId, :providerId, :label, :secretRef, :keyHint,
                            :isDefault, :createdAt, :updatedAt
                        )
                        """)
                .param("id", record.id())
                .param("profileId", record.profileId())
                .param("providerId", record.providerId())
                .param("label", record.label())
                .param("secretRef", record.secretRef())
                .param("keyHint", record.keyHint())
                .param("isDefault", record.isDefault() ? 1 : 0)
                .param("createdAt", record.createdAt().toString())
                .param("updatedAt", record.updatedAt().toString())
                .update();
    }

    public void clearDefaultForProvider(String profileId, String providerId, Instant now) {
        jdbcClient
                .sql(
                        """
                        UPDATE model_api_keys
                        SET is_default = 0, updated_at = :updatedAt
                        WHERE profile_id = :profileId AND provider_id = :providerId AND is_default = 1
                        """)
                .param("profileId", profileId)
                .param("providerId", providerId)
                .param("updatedAt", now.toString())
                .update();
    }

    public void setDefault(String profileId, String id, Instant now) {
        jdbcClient
                .sql(
                        """
                        UPDATE model_api_keys
                        SET is_default = 1, updated_at = :updatedAt
                        WHERE profile_id = :profileId AND id = :id
                        """)
                .param("profileId", profileId)
                .param("id", id)
                .param("updatedAt", now.toString())
                .update();
    }

    public void renameLabel(String profileId, String id, String label, Instant now) {
        jdbcClient
                .sql(
                        """
                        UPDATE model_api_keys
                        SET label = :label, updated_at = :updatedAt
                        WHERE profile_id = :profileId AND id = :id
                        """)
                .param("profileId", profileId)
                .param("id", id)
                .param("label", label)
                .param("updatedAt", now.toString())
                .update();
    }

    public boolean deleteByProfileAndId(String profileId, String id) {
        int rows =
                jdbcClient
                        .sql(
                                """
                                DELETE FROM model_api_keys
                                WHERE profile_id = :profileId AND id = :id
                                """)
                        .param("profileId", profileId)
                        .param("id", id)
                        .update();
        return rows > 0;
    }

    private ModelApiKeyRecord mapRow(ResultSet rs, int rowNum) throws SQLException {
        return new ModelApiKeyRecord(
                rs.getString("id"),
                rs.getString("profile_id"),
                rs.getString("provider_id"),
                rs.getString("label"),
                rs.getString("secret_ref"),
                rs.getString("key_hint"),
                rs.getInt("is_default") == 1,
                Instant.parse(rs.getString("created_at")),
                Instant.parse(rs.getString("updated_at")));
    }
}
