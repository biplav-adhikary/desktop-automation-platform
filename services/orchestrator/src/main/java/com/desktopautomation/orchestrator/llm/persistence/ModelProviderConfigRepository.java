package com.desktopautomation.orchestrator.llm.persistence;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/** SQLite repository for profile-scoped {@code model_provider_configs} rows (zero secrets). */
@Repository
public class ModelProviderConfigRepository {

    private final JdbcClient jdbcClient;

    public ModelProviderConfigRepository(JdbcClient jdbcClient) {
        this.jdbcClient = jdbcClient;
    }

    public List<ModelProviderConfigRecord> findAllByProfile(String profileId) {
        return jdbcClient
                .sql(
                        """
                        SELECT id, profile_id, provider_id, model_id, base_url, secret_ref,
                               is_active, privacy_acknowledged_at, created_at, updated_at
                        FROM model_provider_configs
                        WHERE profile_id = :profileId
                        ORDER BY is_active DESC, updated_at DESC
                        """)
                .param("profileId", profileId)
                .query(this::mapRow)
                .list();
    }

    public Optional<ModelProviderConfigRecord> findByProfileAndProvider(
            String profileId, String providerId) {
        return jdbcClient
                .sql(
                        """
                        SELECT id, profile_id, provider_id, model_id, base_url, secret_ref,
                               is_active, privacy_acknowledged_at, created_at, updated_at
                        FROM model_provider_configs
                        WHERE profile_id = :profileId AND provider_id = :providerId
                        """)
                .param("profileId", profileId)
                .param("providerId", providerId)
                .query(this::mapRow)
                .optional();
    }

    public Optional<ModelProviderConfigRecord> findActiveByProfile(String profileId) {
        return jdbcClient
                .sql(
                        """
                        SELECT id, profile_id, provider_id, model_id, base_url, secret_ref,
                               is_active, privacy_acknowledged_at, created_at, updated_at
                        FROM model_provider_configs
                        WHERE profile_id = :profileId AND is_active = 1
                        LIMIT 1
                        """)
                .param("profileId", profileId)
                .query(this::mapRow)
                .optional();
    }

    public void deactivateAllForProfile(String profileId, Instant now) {
        jdbcClient
                .sql(
                        """
                        UPDATE model_provider_configs
                        SET is_active = 0, updated_at = :updatedAt
                        WHERE profile_id = :profileId AND is_active = 1
                        """)
                .param("profileId", profileId)
                .param("updatedAt", now.toString())
                .update();
    }

    public void upsert(ModelProviderConfigRecord record) {
        jdbcClient
                .sql(
                        """
                        INSERT INTO model_provider_configs (
                            id, profile_id, provider_id, model_id, base_url, secret_ref,
                            is_active, privacy_acknowledged_at, created_at, updated_at
                        ) VALUES (
                            :id, :profileId, :providerId, :modelId, :baseUrl, :secretRef,
                            :isActive, :privacyAcknowledgedAt, :createdAt, :updatedAt
                        )
                        ON CONFLICT(profile_id, provider_id) DO UPDATE SET
                            model_id = excluded.model_id,
                            base_url = excluded.base_url,
                            secret_ref = excluded.secret_ref,
                            is_active = excluded.is_active,
                            privacy_acknowledged_at = COALESCE(
                                excluded.privacy_acknowledged_at,
                                model_provider_configs.privacy_acknowledged_at
                            ),
                            updated_at = excluded.updated_at
                        """)
                .param("id", record.id())
                .param("profileId", record.profileId())
                .param("providerId", record.providerId())
                .param("modelId", record.modelId())
                .param("baseUrl", record.baseUrl())
                .param("secretRef", record.secretRef())
                .param("isActive", record.active() ? 1 : 0)
                .param(
                        "privacyAcknowledgedAt",
                        record.privacyAcknowledgedAt() == null
                                ? null
                                : record.privacyAcknowledgedAt().toString())
                .param("createdAt", record.createdAt().toString())
                .param("updatedAt", record.updatedAt().toString())
                .update();
    }

    public void updateSecretRef(
            String profileId, String providerId, String secretRef, Instant now) {
        jdbcClient
                .sql(
                        """
                        UPDATE model_provider_configs
                        SET secret_ref = :secretRef, updated_at = :updatedAt
                        WHERE profile_id = :profileId AND provider_id = :providerId
                        """)
                .param("profileId", profileId)
                .param("providerId", providerId)
                .param("secretRef", secretRef)
                .param("updatedAt", now.toString())
                .update();
    }

    public boolean deleteByProfileAndProvider(String profileId, String providerId) {
        int rows =
                jdbcClient
                        .sql(
                                """
                                DELETE FROM model_provider_configs
                                WHERE profile_id = :profileId AND provider_id = :providerId
                                """)
                        .param("profileId", profileId)
                        .param("providerId", providerId)
                        .update();
        return rows > 0;
    }

    private ModelProviderConfigRecord mapRow(ResultSet rs, int rowNum) throws SQLException {
        String privacyTs = rs.getString("privacy_acknowledged_at");
        return new ModelProviderConfigRecord(
                rs.getString("id"),
                rs.getString("profile_id"),
                rs.getString("provider_id"),
                rs.getString("model_id"),
                rs.getString("base_url"),
                rs.getString("secret_ref"),
                rs.getInt("is_active") == 1,
                privacyTs == null || privacyTs.isBlank() ? null : Instant.parse(privacyTs),
                Instant.parse(rs.getString("created_at")),
                Instant.parse(rs.getString("updated_at")));
    }
}
