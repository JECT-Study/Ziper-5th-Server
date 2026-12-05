package com.ject.ziper.domain.user.repository;

import java.sql.Timestamp;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.List;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
public class PasswordFailureRepository {
	private final JdbcTemplate jdbc;

	public PasswordFailureRepository(JdbcTemplate jdbc) {
		this.jdbc = jdbc;
	}

	public PasswordFailures findByUserId(long userId) {
		List<PasswordFailures> values = jdbc.query(
				"SELECT failed_attempts, last_failed_at, locked_until FROM ziper.password_failures WHERE user_id = ?",
				(result, row) -> {
					OffsetDateTime lockedUntil = result.getObject("locked_until", OffsetDateTime.class);
					return new PasswordFailures(result.getInt("failed_attempts"),
							result.getObject("last_failed_at", OffsetDateTime.class).toInstant(),
							lockedUntil == null ? null : lockedUntil.toInstant());
				}, userId);
		return values.isEmpty() ? null : values.getFirst();
	}

	public void save(long userId, int failedAttempts, Instant lastFailedAt, Instant lockedUntil) {
		jdbc.update("INSERT INTO ziper.password_failures (user_id, failed_attempts, last_failed_at, locked_until) "
				+ "VALUES (?, ?, ?, ?) ON CONFLICT (user_id) DO UPDATE SET failed_attempts = EXCLUDED.failed_attempts, "
				+ "last_failed_at = EXCLUDED.last_failed_at, locked_until = EXCLUDED.locked_until", userId,
				failedAttempts, Timestamp.from(lastFailedAt), lockedUntil == null ? null : Timestamp.from(lockedUntil));
	}

	public void clear(long userId) {
		jdbc.update("DELETE FROM ziper.password_failures WHERE user_id = ?", userId);
	}

	public record PasswordFailures(int failedAttempts, Instant lastFailedAt, Instant lockedUntil) {
	}
}
