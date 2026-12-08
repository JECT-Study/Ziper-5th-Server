package com.ject.ziper.domain.user.service;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Locale;
import java.util.Optional;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.ject.ziper.domain.user.dto.WithdrawalReason;
import com.ject.ziper.domain.user.entity.OAuthUser;
import com.ject.ziper.domain.user.entity.User;
import com.ject.ziper.domain.user.entity.UserStatus;
import com.ject.ziper.domain.user.repository.OAuthUserRepository;
import com.ject.ziper.domain.user.repository.UserRepository;
import com.ject.ziper.domain.user.repository.WithdrawalRepository;
import com.ject.ziper.global.error.BusinessException;
import com.ject.ziper.global.error.ErrorCode;
import com.ject.ziper.global.persistence.AdvisoryLockRepository;
import com.ject.ziper.global.security.WithdrawnIdentityHasher;

/**
 * 회원 탈퇴를 즉시 영구 삭제로 처리한다(ADR 0025). 재가입 제한 해시와 익명 사유를 남긴 뒤 회원 행을 삭제해 종속 데이터를
 * {@code ON DELETE CASCADE}로 함께 지우고, 연결된 소셜 연동 행도 삭제한다.
 */
@Service
public class UserWithdrawalService {
	public static final Duration REJOIN_RESTRICTION = Duration.ofHours(24);
	public static final int MAX_REASON_DETAIL_LENGTH = 100;

	private final UserRepository users;
	private final OAuthUserRepository oauthUsers;
	private final WithdrawalRepository withdrawals;
	private final WithdrawnIdentityHasher hasher;
	private final AdvisoryLockRepository locks;
	private final Clock clock;

	@Autowired
	public UserWithdrawalService(UserRepository users, OAuthUserRepository oauthUsers, WithdrawalRepository withdrawals,
			WithdrawnIdentityHasher hasher, AdvisoryLockRepository locks) {
		this(users, oauthUsers, withdrawals, hasher, locks, Clock.systemUTC());
	}

	public UserWithdrawalService(UserRepository users, OAuthUserRepository oauthUsers, WithdrawalRepository withdrawals,
			WithdrawnIdentityHasher hasher, AdvisoryLockRepository locks, Clock clock) {
		this.users = users;
		this.oauthUsers = oauthUsers;
		this.withdrawals = withdrawals;
		this.hasher = hasher;
		this.locks = locks;
		this.clock = clock;
	}

	@Transactional
	public void withdraw(Long userId, WithdrawalReason reason, String rawReasonDetail) {
		if (userId == null || userId <= 0L) {
			throw new BusinessException(ErrorCode.UNAUTHORIZED);
		}
		String reasonDetail = normalizeDetail(reason, rawReasonDetail);
		// 상품·보드 쓰기, 같은 계정의 소셜 로그인·가입 진입과 직렬화한다.
		locks.lock("board:" + userId);
		locks.lock("product-card:" + userId);
		User user = users.findById(userId).filter(found -> found.getStatus() == UserStatus.ACTIVE)
				.orElseThrow(() -> new BusinessException(ErrorCode.UNAUTHORIZED));
		Optional<OAuthUser> oauthUser = Optional.ofNullable(user.getOauthConnectId()).flatMap(oauthUsers::findById);
		oauthUser.ifPresent(
				connected -> locks.lock("oauth:" + connected.getProvider().name() + ":" + connected.getProviderId()));
		String email = user.getEmail() == null ? null : user.getEmail().toLowerCase(Locale.ROOT);
		if (email != null) {
			locks.lock("email:" + email);
		}

		Instant now = clock.instant();
		Instant blockedUntil = now.plus(REJOIN_RESTRICTION);
		withdrawals.deleteExpiredRestrictions(now);
		if (email != null) {
			withdrawals.restrict(hasher.email(email), blockedUntil);
		}
		oauthUser.ifPresent(connected -> withdrawals
				.restrict(hasher.oauth(connected.getProvider(), connected.getProviderId()), blockedUntil));
		withdrawals.recordReason(reason, reasonDetail, now);

		withdrawals.deleteUser(userId);
		oauthUser.ifPresent(connected -> withdrawals.deleteOAuthUser(connected.getId()));
	}

	private static String normalizeDetail(WithdrawalReason reason, String rawReasonDetail) {
		if (reason == null) {
			throw new BusinessException(ErrorCode.INVALID_REQUEST);
		}
		if (reason != WithdrawalReason.OTHER) {
			return null;
		}
		String detail = rawReasonDetail == null ? "" : rawReasonDetail.strip();
		if (detail.isEmpty() || detail.codePointCount(0, detail.length()) > MAX_REASON_DETAIL_LENGTH) {
			throw new BusinessException(ErrorCode.INVALID_REQUEST);
		}
		return detail;
	}
}
