package com.ject.ziper.domain.user.repository;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;

import com.ject.ziper.domain.user.dto.WithdrawalReason;

/** 탈퇴 회원 삭제, 24시간 재가입 제한 해시, 익명 탈퇴 사유를 다룬다(ADR 0025). */
@Repository
public class WithdrawalRepository {
	private final JdbcTemplate jdbc;
	private final NamedParameterJdbcTemplate namedJdbc;

	public WithdrawalRepository(JdbcTemplate jdbc) {
		this.jdbc = jdbc;
		this.namedJdbc = new NamedParameterJdbcTemplate(jdbc);
	}

	public boolean isRestricted(List<String> identifierHashes, Instant now) {
		if (identifierHashes.isEmpty()) {
			return false;
		}
		MapSqlParameterSource params = new MapSqlParameterSource().addValue("hashes", identifierHashes).addValue("now",
				Timestamp.from(now));
		return Boolean.TRUE.equals(namedJdbc.queryForObject("""
				SELECT EXISTS (
				    SELECT 1 FROM ziper.withdrawn_identities
				    WHERE identifier_hash IN (:hashes) AND blocked_until > :now
				)
				""", params, Boolean.class));
	}

	public void restrict(String identifierHash, Instant blockedUntil) {
		jdbc.update("""
				INSERT INTO ziper.withdrawn_identities (identifier_hash, blocked_until)
				VALUES (?, ?)
				ON CONFLICT (identifier_hash) DO UPDATE
				SET blocked_until = GREATEST(ziper.withdrawn_identities.blocked_until, EXCLUDED.blocked_until)
				""", identifierHash, Timestamp.from(blockedUntil));
	}

	public int deleteExpiredRestrictions(Instant now) {
		return jdbc.update("DELETE FROM ziper.withdrawn_identities WHERE blocked_until <= ?", Timestamp.from(now));
	}

	public void recordReason(WithdrawalReason reason, String reasonDetail, Instant withdrawnAt) {
		jdbc.update("INSERT INTO ziper.withdrawal_reasons (reason, reason_detail, withdrawn_at) VALUES (?, ?, ?)",
				reason.name(), reasonDetail, Timestamp.from(withdrawnAt));
	}

	/** 회원 행을 삭제해 세션·보드·상품·태그 등 종속 행을 {@code ON DELETE CASCADE}로 함께 지운다. */
	public int deleteUser(long userId) {
		return jdbc.update("DELETE FROM ziper.users WHERE id = ?", userId);
	}

	public int deleteOAuthUser(long oauthUserId) {
		return jdbc.update("DELETE FROM ziper.oauth_users WHERE id = ?", oauthUserId);
	}
}
