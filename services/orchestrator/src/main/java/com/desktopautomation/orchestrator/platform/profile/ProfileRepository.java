package com.desktopautomation.orchestrator.platform.profile;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/** SQLite repository for local user profiles. */
@Repository
public class ProfileRepository {

    public static final String DEFAULT_PROFILE_ID = "default";

    private final JdbcClient jdbc;

    public ProfileRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    public Optional<Profile> findById(String id) {
        return jdbc.sql(
                        "SELECT id, display_name, is_default, created_at, updated_at"
                                + " FROM profiles WHERE id = :id")
                .param("id", id)
                .query((rs, rowNum) ->
                        new Profile(
                                rs.getString("id"),
                                rs.getString("display_name"),
                                rs.getInt("is_default") == 1,
                                Instant.parse(rs.getString("created_at")),
                                Instant.parse(rs.getString("updated_at"))))
                .optional();
    }

    public List<Profile> findAll() {
        return jdbc.sql(
                        "SELECT id, display_name, is_default, created_at, updated_at"
                                + " FROM profiles ORDER BY is_default DESC, id ASC")
                .query((rs, rowNum) ->
                        new Profile(
                                rs.getString("id"),
                                rs.getString("display_name"),
                                rs.getInt("is_default") == 1,
                                Instant.parse(rs.getString("created_at")),
                                Instant.parse(rs.getString("updated_at"))))
                .list();
    }

    public Profile create(String id, String displayName, boolean isDefault) {
        Instant now = Instant.now();
        jdbc.sql(
                        "INSERT INTO profiles (id, display_name, is_default, created_at,"
                                + " updated_at) VALUES (:id, :displayName, :isDefault, :createdAt,"
                                + " :updatedAt)")
                .param("id", id)
                .param("displayName", displayName)
                .param("isDefault", isDefault ? 1 : 0)
                .param("createdAt", now.toString())
                .param("updatedAt", now.toString())
                .update();
        return new Profile(id, displayName, isDefault, now, now);
    }
}
