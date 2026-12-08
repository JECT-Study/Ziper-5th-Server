package com.ject.ziper.domain.auth.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.catchThrowableOfType;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.Base64;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Random;
import java.util.concurrent.atomic.AtomicInteger;

import org.junit.jupiter.api.Test;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.transaction.TransactionStatus;
import org.springframework.transaction.support.TransactionCallback;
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

class EmailLoginStateMachinePropertyTest {
	private static final long SEED = 0x5EED9402L;
	private static final String SECRET_BASE64 = Base64.getEncoder()
			.encodeToString("0123456789abcdef0123456789abcdef".getBytes());
	private static final String VALID_PASSWORD = "valid123!";
	private static final String WRONG_PASSWORD = "wrong123!";
	private static final Duration LOCK_DURATION = Duration.ofMinutes(30);

	@Test
	void 무작위로그인시퀀스와시간이동이주어졌을때_상태기계오라클과비교하면_육천회전이가모두일치한다() {
		Random random = new Random(SEED);
		for (int scenario = 0; scenario < 200; scenario++) {
			Harness harness = new Harness(Instant.parse("2026-11-23T00:00:00Z"));
			Map<String, OracleState> oracle = new HashMap<>();

			String[] emails = {"active@example.com", "ACTIVE@example.com", "withdrawn@example.com", "oauth@example.com",
					"missing@example.com"};
			String[] ips = {"203.0.113.1", "203.0.113.2", "2001:db8:0:1::/64"};
			Duration[] deltas = {Duration.ZERO, Duration.ofMillis(1), Duration.ofMinutes(10),
					Duration.ofMinutes(29).plusSeconds(59).plusMillis(999), Duration.ofMinutes(30),
					Duration.ofMinutes(30).plusMillis(1), Duration.ofMinutes(45)};

			for (int step = 0; step < 30; step++) {
				if (random.nextInt(7) == 0) {
					harness.clock.advance(deltas[random.nextInt(deltas.length)]);
				}
				if (random.nextInt(8) == 0) {
					Instant now = harness.clock.instant();
					harness.cleaner.deleteExpiredFailures();
					Instant cutoff = now.minus(LOCK_DURATION);
					oracle.entrySet().removeIf(entry -> {
						OracleState st = entry.getValue();
						return !st.lastFailedAt().isAfter(cutoff)
								&& (st.lockedUntil() == null || !st.lockedUntil().isAfter(now));
					});
					assertStoreMatchesOracle(harness.store, oracle);
					continue;
				}

				String rawEmail = emails[random.nextInt(emails.length)];
				String ip = ips[random.nextInt(ips.length)];
				boolean useCorrectPassword = random.nextInt(3) == 0;
				String password = useCorrectPassword ? VALID_PASSWORD : WRONG_PASSWORD;

				String normalizedEmail = rawEmail.trim().toLowerCase(Locale.ROOT);
				String requesterKey = harness.hmac.hash("email-login-requester:" + ip);
				String key = normalizedEmail + "|" + requesterKey;
				Instant now = harness.clock.instant();

				int matchesBefore = harness.passwordMatchesCalls.get();
				int findUserBefore = harness.userFindCalls.get();
				Outcome actual = harness.attemptLogin(rawEmail, password, ip);
				int matchesDelta = harness.passwordMatchesCalls.get() - matchesBefore;
				int findUserDelta = harness.userFindCalls.get() - findUserBefore;

				OracleState current = oracle.get(key);
				int effectiveFailures = 0;
				boolean locked = false;
				if (current != null) {
					if (current.lockedUntil() != null) {
						if (current.lockedUntil().isAfter(now)) {
							effectiveFailures = current.failedAttempts();
							locked = true;
						}
					} else if (current.lastFailedAt().plus(LOCK_DURATION).isAfter(now)) {
						effectiveFailures = current.failedAttempts();
					}
				}

				Outcome expected;
				if (locked) {
					expected = Outcome.LOCKED;
					assertThat(matchesDelta).as("scenario=%d step=%d locked must skip password check", scenario, step)
							.isZero();
					assertThat(findUserDelta).as("scenario=%d step=%d locked must skip user lookup", scenario, step)
							.isZero();
				} else {
					assertThat(matchesDelta).as("scenario=%d step=%d unlocked must run password check", scenario, step)
							.isEqualTo(1);
					assertThat(findUserDelta).as("scenario=%d step=%d unlocked must lookup user", scenario, step)
							.isEqualTo(1);
					boolean hasPassword = normalizedEmail.equals("active@example.com")
							|| normalizedEmail.equals("withdrawn@example.com");
					if (!hasPassword || !useCorrectPassword) {
						int nextFailures = effectiveFailures + 1;
						Instant nextLockedUntil = nextFailures >= 5 ? now.plus(LOCK_DURATION) : null;
						oracle.put(key, new OracleState(nextFailures, now, nextLockedUntil));
						expected = nextLockedUntil != null ? Outcome.LOCKED : Outcome.UNAUTHORIZED;
					} else if (normalizedEmail.equals("withdrawn@example.com")) {
						expected = Outcome.FORBIDDEN;
					} else {
						oracle.remove(key);
						expected = Outcome.SUCCESS;
					}
				}

				assertThat(actual).as("scenario=%d step=%d email=%s ip=%s", scenario, step, rawEmail, ip)
						.isEqualTo(expected);
				assertStoreMatchesOracle(harness.store, oracle);
			}
		}
	}

	@Test
	void 삼십분잠금과미잠금만료의나노초경계가주어졌을때_로그인과정리를실행하면_정확한시각에만해제된다() {
		Instant t0 = Instant.parse("2026-11-23T01:00:00Z");
		Harness harness = new Harness(t0);

		// 1) Unlocked failure decay boundary: 4 failures at T0.
		for (int i = 0; i < 4; i++) {
			assertThat(harness.attemptLogin("active@example.com", WRONG_PASSWORD, "203.0.113.10"))
					.isEqualTo(Outcome.UNAUTHORIZED);
		}
		harness.clock.set(t0.plus(LOCK_DURATION).minusNanos(1));
		harness.cleaner.deleteExpiredFailures();
		assertThat(harness.store).hasSize(1);
		// 5th failure at T0 + 30m - 1ns still counts as 5th -> LOCKED!
		assertThat(harness.attemptLogin("active@example.com", WRONG_PASSWORD, "203.0.113.10"))
				.isEqualTo(Outcome.LOCKED);

		Instant lockedAt = harness.clock.instant();
		// 2) Lockout expiry boundary: T_lock + 30m - 1ns is still locked and skips
		// password check & cleaner!
		harness.clock.set(lockedAt.plus(LOCK_DURATION).minusNanos(1));
		int matchesBefore = harness.passwordMatchesCalls.get();
		assertThat(harness.attemptLogin("active@example.com", VALID_PASSWORD, "203.0.113.10"))
				.isEqualTo(Outcome.LOCKED);
		assertThat(harness.passwordMatchesCalls.get()).isEqualTo(matchesBefore);
		harness.cleaner.deleteExpiredFailures();
		assertThat(harness.store).hasSize(1);

		// 3) Exact lock expiry T_lock + 30m: unlocked!
		harness.clock.set(lockedAt.plus(LOCK_DURATION));
		assertThat(harness.attemptLogin("active@example.com", WRONG_PASSWORD, "203.0.113.10"))
				.isEqualTo(Outcome.UNAUTHORIZED);
		LoginFailures resetRow = harness.store.values().iterator().next();
		assertThat(resetRow.failedAttempts()).isEqualTo(1);
		assertThat(resetRow.lockedUntil()).isNull();

		// 4) Exact unlocked decay T_reset + 30m: cleaner deletes and login resets!
		Instant resetAt = harness.clock.instant();
		harness.clock.set(resetAt.plus(LOCK_DURATION));
		harness.cleaner.deleteExpiredFailures();
		assertThat(harness.store).isEmpty();
	}

	@Test
	void 만료행이배치크기배수로존재할때_정리작업을실행하면_전부삭제하고정상종료한다() {
		Instant t0 = Instant.parse("2026-11-23T02:00:00Z");
		Harness harness = new Harness(t0);
		String key = "a".repeat(64);
		for (int i = 0; i < 200; i++) {
			harness.store.put("user" + i + "@example.com|" + key, new LoginFailures(1, t0.minus(LOCK_DURATION), null));
		}
		harness.cleaner.deleteExpiredFailures();
		assertThat(harness.store).isEmpty();
		assertThat(harness.deleteExpiredCalls.get()).isEqualTo(3);
	}

	private static void assertStoreMatchesOracle(Map<String, LoginFailures> store, Map<String, OracleState> oracle) {
		assertThat(store.keySet()).isEqualTo(oracle.keySet());
		for (Map.Entry<String, LoginFailures> entry : store.entrySet()) {
			LoginFailures actual = entry.getValue();
			OracleState expected = oracle.get(entry.getKey());
			assertThat(actual.failedAttempts()).isBetween(1, 5);
			assertThat(actual.lockedUntil() != null).isEqualTo(actual.failedAttempts() == 5);
			assertThat(actual.failedAttempts()).isEqualTo(expected.failedAttempts());
			assertThat(actual.lastFailedAt()).isEqualTo(expected.lastFailedAt());
			assertThat(actual.lockedUntil()).isEqualTo(expected.lockedUntil());
		}
	}

	private enum Outcome {
		SUCCESS,
		UNAUTHORIZED,
		FORBIDDEN,
		LOCKED
	}

	private record OracleState(int failedAttempts, Instant lastFailedAt, Instant lockedUntil) {
	}

	private static final class MutableClock extends Clock {
		private Instant current;

		MutableClock(Instant initial) {
			this.current = initial;
		}

		void set(Instant instant) {
			this.current = instant;
		}

		void advance(Duration delta) {
			this.current = this.current.plus(delta);
		}

		@Override
		public ZoneId getZone() {
			return ZoneOffset.UTC;
		}

		@Override
		public Clock withZone(ZoneId zone) {
			return this;
		}

		@Override
		public Instant instant() {
			return current;
		}
	}

	private static final class Harness {
		final MutableClock clock;
		final EmailCodeHmac hmac = new EmailCodeHmac(SECRET_BASE64);
		final Map<String, LoginFailures> store = new HashMap<>();
		final AtomicInteger passwordMatchesCalls = new AtomicInteger();
		final AtomicInteger userFindCalls = new AtomicInteger();
		final AtomicInteger deleteExpiredCalls = new AtomicInteger();
		final EmailLoginService service;
		final EmailLoginFailureCleaner cleaner;

		Harness(Instant initial) {
			this.clock = new MutableClock(initial);
			User active = User.createEmailUser("active@example.com", "hash:" + VALID_PASSWORD, "활성", false,
					initial.minusSeconds(60));
			User withdrawn = User.createEmailUser("withdrawn@example.com", "hash:" + VALID_PASSWORD, "탈퇴", false,
					initial.minusSeconds(60));
			ReflectionTestUtils.setField(withdrawn, "status", UserStatus.WITHDRAWN);
			User oauth = User.createOAuthUser("oauth@example.com", "소셜", 1L, false, initial.minusSeconds(60));
			Map<String, User> usersMap = Map.of("active@example.com", active, "withdrawn@example.com", withdrawn,
					"oauth@example.com", oauth);

			UserRepository users = mock(UserRepository.class);
			when(users.findByEmail(anyString())).thenAnswer(invocation -> {
				userFindCalls.incrementAndGet();
				return Optional.ofNullable(usersMap.get(invocation.getArgument(0)));
			});

			PasswordEncoder passwords = mock(PasswordEncoder.class);
			when(passwords.encode(any())).thenAnswer(invocation -> "hash:" + invocation.getArgument(0));
			when(passwords.matches(any(), any())).thenAnswer(invocation -> {
				passwordMatchesCalls.incrementAndGet();
				return ("hash:" + invocation.getArgument(0)).equals(invocation.getArgument(1));
			});

			AuthService authService = mock(AuthService.class);
			when(authService.startSession(any(), any())).thenReturn(new TokenResponse("access", "refresh", null));

			EmailLoginFailureRepository repository = mock(EmailLoginFailureRepository.class);
			when(repository.findByEmailAndRequesterKey(anyString(), anyString()))
					.thenAnswer(inv -> store.get(inv.getArgument(0) + "|" + inv.getArgument(1)));
			doAnswer(inv -> {
				store.put(inv.getArgument(0) + "|" + inv.getArgument(1),
						new LoginFailures(inv.getArgument(2), inv.getArgument(3), inv.getArgument(4)));
				return null;
			}).when(repository).saveFailures(anyString(), anyString(), anyInt(), any(), any());
			doAnswer(inv -> {
				store.remove(inv.getArgument(0) + "|" + inv.getArgument(1));
				return null;
			}).when(repository).clearFailures(anyString(), anyString());
			when(repository.deleteExpired(any(), any())).thenAnswer(inv -> {
				deleteExpiredCalls.incrementAndGet();
				Instant cutoff = inv.getArgument(0);
				Instant now = inv.getArgument(1);
				List<String> expiredKeys = store.entrySet().stream()
						.filter(e -> !e.getValue().lastFailedAt().isAfter(cutoff)
								&& (e.getValue().lockedUntil() == null || !e.getValue().lockedUntil().isAfter(now)))
						.sorted(Comparator.comparing(e -> e.getValue().lastFailedAt()))
						.limit(EmailLoginFailureRepository.DELETE_BATCH_SIZE).map(Map.Entry::getKey).toList();
				expiredKeys.forEach(store::remove);
				return expiredKeys.size();
			});

			AdvisoryLockRepository locks = mock(AdvisoryLockRepository.class);
			TransactionTemplate transactions = new TransactionTemplate() {
				@Override
				public <T> T execute(TransactionCallback<T> action) {
					return action.doInTransaction(mock(TransactionStatus.class));
				}
			};
			SecurityProperties security = new SecurityProperties(SECRET_BASE64, "ziper-server", "ziper-api", List.of());
			this.service = new EmailLoginService(users, passwords, authService, repository, locks, transactions,
					security, clock);
			this.cleaner = new EmailLoginFailureCleaner(repository, clock);
		}

		Outcome attemptLogin(String email, String password, String ip) {
			BusinessException exception = catchThrowableOfType(BusinessException.class,
					() -> service.login(email, password, "JUnit", ip));
			if (exception == null) {
				return Outcome.SUCCESS;
			}
			ErrorCode code = exception.errorCode();
			if (code == ErrorCode.UNAUTHORIZED) {
				return Outcome.UNAUTHORIZED;
			}
			if (code == ErrorCode.FORBIDDEN) {
				return Outcome.FORBIDDEN;
			}
			if (code == ErrorCode.LOGIN_ATTEMPTS_EXCEEDED) {
				return Outcome.LOCKED;
			}
			throw exception;
		}
	}

	@Test
	void 정규화후길이가255자를넘거나널문자가있을때_로그인을시도하면_400예외로거부한다() {
		Harness harness = new Harness(Instant.parse("2026-11-23T03:00:00Z"));
		String expanding = "\u0130".repeat(30) + "@" + "b".repeat(60) + "." + "c".repeat(60) + "." + "d".repeat(60)
				+ "." + "e".repeat(29) + ".example.com";
		assertThatThrownBy(() -> harness.service.login(expanding, WRONG_PASSWORD, "JUnit", "203.0.113.1"))
				.isInstanceOf(BusinessException.class).extracting("errorCode").isEqualTo(ErrorCode.INVALID_REQUEST);
		assertThatThrownBy(
				() -> harness.service.login("mem\u0000ber@example.com", WRONG_PASSWORD, "JUnit", "203.0.113.1"))
				.isInstanceOf(BusinessException.class).extracting("errorCode").isEqualTo(ErrorCode.INVALID_REQUEST);
		assertThat(harness.passwordMatchesCalls.get()).isZero();
	}
}
