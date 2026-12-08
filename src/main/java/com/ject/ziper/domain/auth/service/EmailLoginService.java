package com.ject.ziper.domain.auth.service;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Locale;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

import com.ject.ziper.domain.auth.dto.TokenResponse;
import com.ject.ziper.domain.auth.repository.EmailLoginFailureRepository;
import com.ject.ziper.domain.auth.repository.EmailLoginFailureRepository.LoginFailures;
import com.ject.ziper.domain.user.entity.User;
import com.ject.ziper.domain.user.entity.UserStatus;
import com.ject.ziper.domain.user.repository.UserRepository;
import com.ject.ziper.global.error.BusinessException;
import com.ject.ziper.global.error.ErrorCode;
import com.ject.ziper.global.persistence.AdvisoryLockRepository;
import com.ject.ziper.global.security.EmailCodeHmac;
import com.ject.ziper.global.security.SecurityProperties;

@Service
public class EmailLoginService {
	static final int INPUT_LIMIT = 5;
	static final Duration LOCK_DURATION = Duration.ofMinutes(30);
	private static final int MAX_EMAIL_LENGTH = 255;
	private static final String REQUESTER_PREFIX = "email-login-requester:";
	private static final String LOCK_PREFIX = "login-failure:";

	private final UserRepository users;
	private final PasswordEncoder passwords;
	private final AuthService authService;
	private final EmailLoginFailureRepository loginFailures;
	private final AdvisoryLockRepository locks;
	private final TransactionTemplate transactions;
	private final EmailCodeHmac hmac;
	private final Clock clock;
	private final String missingPasswordHash;

	@Autowired
	public EmailLoginService(UserRepository users, PasswordEncoder passwords, AuthService authService,
			EmailLoginFailureRepository loginFailures, AdvisoryLockRepository locks, TransactionTemplate transactions,
			SecurityProperties security) {
		this(users, passwords, authService, loginFailures, locks, transactions, security, Clock.systemUTC());
	}

	EmailLoginService(UserRepository users, PasswordEncoder passwords, AuthService authService,
			EmailLoginFailureRepository loginFailures, AdvisoryLockRepository locks, TransactionTemplate transactions,
			SecurityProperties security, Clock clock) {
		this.users = users;
		this.passwords = passwords;
		this.authService = authService;
		this.loginFailures = loginFailures;
		this.locks = locks;
		this.transactions = transactions;
		this.hmac = new EmailCodeHmac(security.jwtSecretBase64());
		this.clock = clock;
		this.missingPasswordHash = passwords.encode("unused-password-for-login-comparison");
	}

	/**
	 * 실패 기록은 커밋한 뒤 트랜잭션 밖에서 오류로 응답해 롤백되지 않게 한다. 잠긴 요청은 회원 조회와 비밀번호 해시 비교를 하지 않는다.
	 */
	public TokenResponse login(String email, String password, String userAgent, String clientIp) {
		String normalizedEmail = normalizeEmail(email);
		String requesterKey = hmac.hash(REQUESTER_PREFIX + clientIp);
		LoginResult result = transactions.execute(status -> {
			locks.lock(LOCK_PREFIX + normalizedEmail + ":" + requesterKey);
			Instant now = clock.instant();
			FailureState state = failureState(normalizedEmail, requesterKey, now);
			if (state.locked()) {
				return LoginResult.failed(ErrorCode.LOGIN_ATTEMPTS_EXCEEDED);
			}
			User user = users.findByEmail(normalizedEmail).orElse(null);
			String passwordHash = user == null ? null : user.getPasswordHash();
			boolean matches = passwords.matches(password, passwordHash == null ? missingPasswordHash : passwordHash);
			if (passwordHash == null || !matches) {
				int failures = state.failedAttempts() + 1;
				Instant lockedUntil = failures >= INPUT_LIMIT ? now.plus(LOCK_DURATION) : null;
				loginFailures.saveFailures(normalizedEmail, requesterKey, failures, now, lockedUntil);
				return LoginResult
						.failed(lockedUntil != null ? ErrorCode.LOGIN_ATTEMPTS_EXCEEDED : ErrorCode.UNAUTHORIZED);
			}
			if (user.getStatus() != UserStatus.ACTIVE) {
				return LoginResult.failed(ErrorCode.FORBIDDEN);
			}
			loginFailures.clearFailures(normalizedEmail, requesterKey);
			user.recordLogin(now);
			return LoginResult.succeeded(authService.startSession(user, userAgent));
		});
		if (result.error() != null) {
			throw new BusinessException(result.error());
		}
		return result.tokens();
	}

	private String normalizeEmail(String email) {
		if (email == null) {
			throw new BusinessException(ErrorCode.INVALID_REQUEST);
		}
		String normalized = email.trim().toLowerCase(Locale.ROOT);
		if (normalized.isEmpty() || normalized.length() > MAX_EMAIL_LENGTH || normalized.indexOf('\0') >= 0) {
			throw new BusinessException(ErrorCode.INVALID_REQUEST);
		}
		return normalized;
	}

	private FailureState failureState(String email, String requesterKey, Instant now) {
		LoginFailures failures = loginFailures.findByEmailAndRequesterKey(email, requesterKey);
		if (failures == null) {
			return FailureState.NONE;
		}
		if (failures.lockedUntil() != null) {
			return failures.lockedUntil().isAfter(now)
					? new FailureState(failures.failedAttempts(), failures.lockedUntil())
					: FailureState.NONE;
		}
		return failures.lastFailedAt().plus(LOCK_DURATION).isAfter(now)
				? new FailureState(failures.failedAttempts(), null)
				: FailureState.NONE;
	}

	private record FailureState(int failedAttempts, Instant lockedUntil) {
		static final FailureState NONE = new FailureState(0, null);

		boolean locked() {
			return lockedUntil != null;
		}
	}

	private record LoginResult(TokenResponse tokens, ErrorCode error) {
		static LoginResult succeeded(TokenResponse tokens) {
			return new LoginResult(tokens, null);
		}

		static LoginResult failed(ErrorCode error) {
			return new LoginResult(null, error);
		}
	}
}
