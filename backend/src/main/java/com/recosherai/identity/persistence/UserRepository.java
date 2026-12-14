package com.recosherai.identity.persistence;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import com.recosherai.identity.domain.AppUser;
import com.recosherai.identity.domain.Role;

@Repository
public class UserRepository {

    private static final String COLUMNS =
            "id, username, password_hash, role, enabled, created_at";

    private final JdbcTemplate jdbc;

    public UserRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public Optional<AppUser> findByUsername(String username) {
        if (username == null || username.isBlank()) {
            return Optional.empty();
        }
        List<AppUser> rows = jdbc.query(
                "SELECT " + COLUMNS + " FROM users WHERE lower(username) = lower(?)",
                this::map,
                username.trim());
        return rows.stream().findFirst();
    }

    public Optional<AppUser> findById(UUID id) {
        List<AppUser> rows = jdbc.query(
                "SELECT " + COLUMNS + " FROM users WHERE id = ?",
                this::map,
                id);
        return rows.stream().findFirst();
    }

    public AppUser create(String username, String passwordHash, Role role) {
        UUID id = UUID.randomUUID();
        jdbc.update(
                """
                INSERT INTO users (id, username, password_hash, role)
                VALUES (?, ?, ?, ?)
                """,
                id,
                username,
                passwordHash,
                role.name());
        Instant createdAt = jdbc.queryForObject(
                "SELECT created_at FROM users WHERE id = ?",
                java.sql.Timestamp.class,
                id).toInstant();
        return new AppUser(id, username, passwordHash, role, true, createdAt);
    }

    public long countByRole(Role role) {
        Long count = jdbc.queryForObject(
                "SELECT count(*) FROM users WHERE role = ?", Long.class, role.name());
        return count == null ? 0L : count;
    }

    public boolean deleteById(UUID id) {
        return jdbc.update("DELETE FROM users WHERE id = ?", id) > 0;
    }

    private AppUser map(ResultSet resultSet, int rowNumber) throws SQLException {
        return new AppUser(
                resultSet.getObject("id", UUID.class),
                resultSet.getString("username"),
                resultSet.getString("password_hash"),
                Role.valueOf(resultSet.getString("role")),
                resultSet.getBoolean("enabled"),
                resultSet.getTimestamp("created_at").toInstant());
    }
}
