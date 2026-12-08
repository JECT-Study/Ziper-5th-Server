package com.ject.ziper.domain.user.service;

import java.time.Duration;
import java.time.Instant;

import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

import com.ject.ziper.domain.user.entity.User;
import com.ject.ziper.domain.user.entity.UserStatus;
import com.ject.ziper.domain.user.repository.PasswordFailureRepository;
import com.ject.ziper.domain.user.repository.PasswordFailureRepository.PasswordFailures;
import com.ject.ziper.domain.user.repository.UserRepository;
import com.ject.ziper.global.error.BusinessException;
import com.ject.ziper.global.error.ErrorCode;
import com.ject.ziper.global.persistence.AdvisoryLockRepository;
import com.ject.ziper.global.security.PasswordPolicy;

import io.sentry.spring.jakarta.tracing.SentrySpan;

@Service
public class UserPasswordService {
	private static final int INPUT_LIMIT = 5;
	// 오입력 5회에 도달하면 이 시간 동안 확인을 막고, 지나면 횟수를 초기화한다.
	// 잠기지 않은 실패 기록도 마지막 실패 후 이 시간이 지나면 초기화한다.
	private static final Duration LOCK_DURATION = Duration.ofMinutes(30);

	private final UserRepository users;
	private final PasswordFailureRepository failures;
	private final PasswordEncoder passwordEncoder;
	private final AdvisoryLockRepository locks;
	private final TransactionTemplate transactions;

	public UserPasswordService(UserRepository users, PasswordFailureRepository failures,
			PasswordEncoder passwordEncoder, AdvisoryLockRepository locks, TransactionTemplate transactions) {
		this.users = users;
		this.failures = failures;
		this.passwordEncoder = passwordEncoder;
		this.locks = locks;
		this.transactions = transactions;
	}

	@SentrySpan(operation = "service", description = "UserPasswordService.changePassword")
	public void changePassword(Long userId, String currentPassword, String newPassword) {
		// 오입력 기록은 거부 응답과 함께 커밋해야 하므로 예외 대신 오류 코드를 반환하고 트랜잭션 밖에서 던진다.
		ErrorCode failure = transactions.execute(status -> {
			locks.lock("user:" + userId);
			User user = users.findById(userId).orElseThrow(() -> new BusinessException(ErrorCode.UNAUTHORIZED));
			if (user.getStatus() != UserStatus.ACTIVE) {
				return ErrorCode.UNAUTHORIZED;
			}
			if (!user.hasPassword()) {
				return ErrorCode.PASSWORD_CHANGE_NOT_SUPPORTED;
			}
			Instant now = Instant.now();
			int failedAttempts = activeFailures(userId, now);
			if (failedAttempts >= INPUT_LIMIT) {
				return ErrorCode.PASSWORD_ATTEMPTS_EXCEEDED;
			}
			if (!PasswordPolicy.isWithinBcryptLimit(currentPassword)
					|| !passwordEncoder.matches(currentPassword, user.getPasswordHash())) {
				int attempts = failedAttempts + 1;
				Instant lockedUntil = attempts >= INPUT_LIMIT ? now.plus(LOCK_DURATION) : null;
				failures.save(userId, attempts, now, lockedUntil);
				return lockedUntil != null ? ErrorCode.PASSWORD_ATTEMPTS_EXCEEDED : ErrorCode.CURRENT_PASSWORD_MISMATCH;
			}
			failures.clear(userId);
			if (!PasswordPolicy.isValid(newPassword)) {
				return ErrorCode.INVALID_PASSWORD;
			}
			if (currentPassword.equals(newPassword)) {
				return ErrorCode.SAME_AS_CURRENT_PASSWORD;
			}
			user.changePassword(passwordEncoder.encode(newPassword));
			return null;
		});
		if (failure != null) {
			throw new BusinessException(failure);
		}
	}

	// 잠금 중이면 INPUT_LIMIT, 잠금이 풀렸거나 마지막 실패 후 LOCK_DURATION이 지났으면 0을 반환한다.
	private int activeFailures(long userId, Instant now) {
		PasswordFailures saved = failures.findByUserId(userId);
		if (saved == null) {
			return 0;
		}
		if (saved.lockedUntil() != null) {
			return saved.lockedUntil().isAfter(now) ? INPUT_LIMIT : 0;
		}
		return saved.lastFailedAt().plus(LOCK_DURATION).isAfter(now) ? saved.failedAttempts() : 0;
	}
}
