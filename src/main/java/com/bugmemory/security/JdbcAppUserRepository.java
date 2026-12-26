package com.bugmemory.security;

import java.sql.Date;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import org.springframework.context.annotation.Profile;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

@Repository
@Profile("!local")
public class JdbcAppUserRepository implements AppUserRepository {

    private final JdbcTemplate jdbcTemplate;

    public JdbcAppUserRepository(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    @Override
    public Optional<AppUserRecord> findByUsername(String username) {
        List<AppUserRecord> rows = jdbcTemplate.query("""
                SELECT id, tenant_id, username, password_hash, role,
                       daily_token_limit, tokens_used_today, quota_reset_date, enabled
                FROM app_user
                WHERE username = ?
                """,
                (rs, rowNum) -> {
                    Date reset = rs.getDate("quota_reset_date");
                    return new AppUserRecord(
                            rs.getLong("id"),
                            rs.getLong("tenant_id"),
                            rs.getString("username"),
                            rs.getString("password_hash"),
                            rs.getString("role"),
                            rs.getInt("daily_token_limit"),
                            rs.getInt("tokens_used_today"),
                            reset == null ? LocalDate.now() : reset.toLocalDate(),
                            rs.getBoolean("enabled")
                    );
                },
                username
        );
        return rows.stream().findFirst();
    }

    @Override
    @Transactional
    public Optional<AppUserRecord> createUser(long tenantId, String username, String passwordHash, String role) {
        List<AppUserRecord> inserted = jdbcTemplate.query("""
                INSERT INTO app_user (tenant_id, username, password_hash, role, daily_token_limit)
                VALUES (?, ?, ?, ?, 20000)
                ON CONFLICT (username) DO NOTHING
                RETURNING id, tenant_id, username, password_hash, role,
                          daily_token_limit, tokens_used_today, quota_reset_date, enabled
                """,
                (rs, rowNum) -> {
                    Date reset = rs.getDate("quota_reset_date");
                    return new AppUserRecord(
                            rs.getLong("id"),
                            rs.getLong("tenant_id"),
                            rs.getString("username"),
                            rs.getString("password_hash"),
                            rs.getString("role"),
                            rs.getInt("daily_token_limit"),
                            rs.getInt("tokens_used_today"),
                            reset == null ? LocalDate.now() : reset.toLocalDate(),
                            rs.getBoolean("enabled")
                    );
                },
                tenantId, username, passwordHash, role
        );
        if (inserted.isEmpty()) {
            return Optional.empty();
        }
        AppUserRecord created = inserted.get(0);
        jdbcTemplate.update("""
                INSERT INTO user_repo_access (user_id, repo_id, permission)
                SELECT ?, id, 'READ'
                FROM repo
                WHERE tenant_id = ?
                ON CONFLICT (user_id, repo_id) DO NOTHING
                """, created.id(), tenantId);
        return Optional.of(created);
    }

    @Override
    public boolean hasRepoAccess(long userId, long tenantId, long repoId) {
        Integer count = jdbcTemplate.queryForObject("""
                SELECT COUNT(*)
                FROM user_repo_access ura
                JOIN app_user u ON u.id = ura.user_id
                JOIN repo r ON r.id = ura.repo_id
                WHERE ura.user_id = ?
                  AND u.tenant_id = ?
                  AND r.tenant_id = ?
                  AND ura.repo_id = ?
                """, Integer.class, userId, tenantId, tenantId, repoId);
        return count != null && count > 0;
    }

    @Override
    @Transactional
    public boolean tryConsumeTokens(long userId, int estimatedTokens) {
        if (estimatedTokens <= 0) {
            return true;
        }
        int updated = jdbcTemplate.update("""
                UPDATE app_user
                SET tokens_used_today = CASE
                        WHEN quota_reset_date < CURRENT_DATE THEN ?
                        ELSE tokens_used_today + ?
                    END,
                    quota_reset_date = CURRENT_DATE
                WHERE id = ?
                  AND enabled = TRUE
                  AND (
                        (quota_reset_date < CURRENT_DATE AND ? <= daily_token_limit)
                        OR (quota_reset_date = CURRENT_DATE AND tokens_used_today + ? <= daily_token_limit)
                  )
                """, estimatedTokens, estimatedTokens, userId, estimatedTokens, estimatedTokens);
        return updated > 0;
    }
}
