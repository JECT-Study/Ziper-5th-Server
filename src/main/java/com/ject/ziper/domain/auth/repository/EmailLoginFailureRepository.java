package com.ject.ziper.domain.auth.repository;

import java.sql.Timestamp;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.List;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
public class EmailLoginFailureRepository {
	public static final int DELETE_BATCH_SIZE = 100;

	private final JdbcTemplate jdbc;

	public EmailLoginFailureRepository(JdbcTemplate jdbc) {
		this.jdbc = jdbc;
	}

	public LoginFailures findByEmailAndRequesterKey(String email, String requesterKey) {
		List<LoginFailures> values = jdbc
				.query("SELECT failed_attempts, last_failed_at, locked_until FROM ziper.email_login_failures "
						+ "WHERE email = ? AND requester_key = ?", (result, row) -> {
							OffsetDateTime lockedUntil = result.getObject("locked_until", OffsetDateTime.class);
							return new LoginFailures(result.getInt("failed_attempts"),
									result.getObject("last_failed_at", OffsetDateTime.class).toInstant(),
									lockedUntil == null ? null : lockedUntil.toInstant());
						}, email, requesterKey);
		return values.isEmpty() ? null : values.getFirst();
	}

	public void saveFailures(String email, String requesterKey, int failedAttempts, Instant lastFailedAt,
			Instant lockedUntil) {
		jdbc.update(
				"INSERT INTO ziper.email_login_failures (email, requester_key, failed_attempts, last_failed_at, "
						+ "locked_until) VALUES (?, ?, ?, ?, ?) ON CONFLICT (email, requester_key) DO UPDATE SET "
						+ "failed_attempts = EXCLUDED.failed_attempts, last_failed_at = EXCLUDED.last_failed_at, "
						+ "locked_until = EXCLUDED.locked_until",
				email, requesterKey, failedAttempts, Timestamp.from(lastFailedAt),
				lockedUntil == null ? null : Timestamp.from(lockedUntil));
	}

	public void clearFailures(String email, String requesterKey) {
		jdbc.update("DELETE FROM ziper.email_login_failures WHERE email = ? AND requester_key = ?", email,
				requesterKey);
	}

	public int deleteExpired(Instant cutoff, Instant now) {
		return jdbc.update("""
				DELETE FROM ziper.email_login_failures WHERE (email, requester_key) IN (
				    SELECT email, requester_key FROM ziper.email_login_failures
				    WHERE last_failed_at <= ? AND (locked_until IS NULL OR locked_until <= ?)
				    ORDER BY last_failed_at LIMIT ? FOR UPDATE SKIP LOCKED
				)
				""", Timestamp.from(cutoff), Timestamp.from(now), DELETE_BATCH_SIZE);
	}

	public record LoginFailures(int failedAttempts, Instant lastFailedAt, Instant lockedUntil) {
	}
}
