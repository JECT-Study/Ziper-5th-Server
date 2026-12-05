package com.ject.ziper.domain.auth;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.clearInvocations;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.ject.ziper.domain.auth.dto.EmailLoginRequest;
import com.ject.ziper.domain.auth.service.EmailLoginFailureCleaner;
import com.ject.ziper.domain.auth.repository.SessionRepository;
import com.ject.ziper.domain.board.repository.ProductBoardRepository;
import com.ject.ziper.domain.user.entity.User;
import com.ject.ziper.domain.user.repository.OAuthUserRepository;
import com.ject.ziper.domain.user.repository.UserRepository;
import com.ject.ziper.global.persistence.PostgresTestSupport;

@SpringBootTest(properties = {"app.security.client-ip.trust-cf-connecting-ip=true",
		"app.security.client-ip.trusted-proxy-cidrs=127.0.0.0/8,::1/128,172.16.0.0/12",
		"app.security.client-ip.proxy-secret=0123456789abcdef0123456789abcdef"})
@ActiveProfiles("test")
@AutoConfigureMockMvc
class EmailLoginLockoutFuzzIntegrationTest extends PostgresTestSupport {
	private static final String PATH = "/api/v1/auth/email/login";
	private static final String SECRET = "0123456789abcdef0123456789abcdef";
	private static final String PASSWORD = "valid123!";
	private static final String WRONG = "wrong123!";
	private static final String PROXY = "172.18.0.2";

	@Autowired
	private MockMvc mvc;
	@Autowired
	private ObjectMapper objectMapper;
	@Autowired
	private JdbcTemplate jdbc;
	@Autowired
	private UserRepository userRepository;
	@Autowired
	private SessionRepository sessionRepository;
	@Autowired
	private ProductBoardRepository productBoardRepository;
	@Autowired
	private OAuthUserRepository oauthUserRepository;
	@Autowired
	private EmailLoginFailureCleaner cleaner;
	@MockitoSpyBean
	private PasswordEncoder passwordEncoder;

	@BeforeEach
	void clean() {
		jdbc.update("DELETE FROM ziper.email_login_failures");
		sessionRepository.deleteAll();
		productBoardRepository.deleteAll();
		userRepository.deleteAll();
		oauthUserRepository.deleteAll();
	}

	@Test
	void 유니코드와길이확장이메일퍼징입력이주어졌을때_로그인을시도하면_500오류없이4xx로처리한다() throws Exception {
		String maxAsciiEmail = "a".repeat(60) + "@" + "b".repeat(60) + "." + "c".repeat(60) + "." + "d".repeat(60)
				+ ".example.com";
		assertThat(maxAsciiEmail.length()).isEqualTo(255);

		// Turkish dotted I (\u0130) expands from 1 char to 2 chars ("i\u0307") under
		// Locale.ROOT.toLowerCase().
		String expandingTurkishEmail = "\u0130".repeat(30) + "@" + "b".repeat(60) + "." + "c".repeat(60) + "."
				+ "d".repeat(60) + "." + "e".repeat(29) + ".example.com";
		assertThat(expandingTurkishEmail.length()).isEqualTo(255);
		assertThat(expandingTurkishEmail.toLowerCase(Locale.ROOT).length()).isEqualTo(285);

		String maxLocalTurkishEmail = "\u0130".repeat(64) + "@" + "b".repeat(60) + "." + "c".repeat(60) + "."
				+ "d".repeat(56) + ".example.com";
		assertThat(maxLocalTurkishEmail.length()).isEqualTo(255);
		assertThat(maxLocalTurkishEmail.toLowerCase(Locale.ROOT).length()).isEqualTo(319);

		List<String> fuzzEmails = List.of(maxAsciiEmail, expandingTurkishEmail, maxLocalTurkishEmail,
				"\u0130@example.com", "A\u0130B@example.com", "\u1e9e@example.com", "A\u03a3@example.com",
				"\u01c5@example.com", "\u1fa8@example.com", "\u212a@example.com", "\u212b@example.com",
				"\u00b5@example.com", "user\u00a0name@example.com", "user\u200bname@example.com",
				" member@example.com ", "\tmember@example.com\t", "member@example.com\u0000",
				"mem\u0000ber@example.com", "mem\r\nber@example.com", "\u1c89@example.com", "한글@example.com",
				"MEMBER@EXAMPLE.COM");

		for (int i = 0; i < fuzzEmails.size(); i++) {
			String candidate = fuzzEmails.get(i);
			int status = login(candidate, WRONG, "203.0.113." + (10 + i)).andReturn().getResponse().getStatus();
			assertThat(status).as("Status for email [%s] (len=%d, lowerLen=%d)", candidate, candidate.length(),
					candidate.trim().toLowerCase(Locale.ROOT).length()).isIn(400, 401, 429);
		}
	}

	@Test
	void 대소문자가다른같은이메일이주어졌을때_로그인을틀리면_하나의실패카운터로잠근다() throws Exception {
		createUser("member@example.com", "회원A", false);
		List<String> variants = List.of("member@example.com", "MEMBER@EXAMPLE.COM", "Member@Example.com",
				"mEmBeR@eXaMpLe.CoM");
		for (String variant : variants) {
			login(variant, WRONG, "203.0.113.80").andExpect(status().isUnauthorized());
		}
		login("MEMBER@example.com", WRONG, "203.0.113.80").andExpect(status().isTooManyRequests())
				.andExpect(jsonPath("$.code").value("LOGIN_ATTEMPTS_EXCEEDED"));
		assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM ziper.email_login_failures", Integer.class)).isEqualTo(1);
	}

	@Test
	void 잠긴계정에재시도가들어왔을때_로그인을시도하면_잠금해제시각이연장되지않는다() throws Exception {
		createUser("member@example.com", "회원A", false);
		for (int i = 1; i <= 5; i++) {
			login("member@example.com", WRONG, "203.0.113.81").andExpect(status().is(i < 5 ? 401 : 429));
		}
		Instant lockedUntilBefore = jdbc
				.queryForObject("SELECT locked_until FROM ziper.email_login_failures", OffsetDateTime.class)
				.toInstant();
		Instant lastFailedBefore = jdbc
				.queryForObject("SELECT last_failed_at FROM ziper.email_login_failures", OffsetDateTime.class)
				.toInstant();

		Thread.sleep(20);
		clearInvocations(passwordEncoder);
		login("member@example.com", WRONG, "203.0.113.81").andExpect(status().isTooManyRequests());
		login("member@example.com", PASSWORD, "203.0.113.81").andExpect(status().isTooManyRequests());
		verify(passwordEncoder, never()).matches(any(), any());

		Instant lockedUntilAfter = jdbc
				.queryForObject("SELECT locked_until FROM ziper.email_login_failures", OffsetDateTime.class)
				.toInstant();
		Instant lastFailedAfter = jdbc
				.queryForObject("SELECT last_failed_at FROM ziper.email_login_failures", OffsetDateTime.class)
				.toInstant();
		assertThat(lockedUntilAfter).isEqualTo(lockedUntilBefore);
		assertThat(lastFailedAfter).isEqualTo(lastFailedBefore);
	}

	@Test
	void 탈퇴한회원이주어졌을때_오답과정답을섞어시도하면_정답403은횟수를유지하고5회실패후잠근다() throws Exception {
		createUser("withdrawn@example.com", "탈퇴회원", true);
		for (int i = 0; i < 4; i++) {
			login("withdrawn@example.com", WRONG, "203.0.113.82").andExpect(status().isUnauthorized());
		}
		login("withdrawn@example.com", PASSWORD, "203.0.113.82").andExpect(status().isForbidden());
		assertThat(jdbc.queryForObject("SELECT failed_attempts FROM ziper.email_login_failures", Integer.class))
				.isEqualTo(4);

		login("withdrawn@example.com", WRONG, "203.0.113.82").andExpect(status().isTooManyRequests());
		clearInvocations(passwordEncoder);
		login("withdrawn@example.com", PASSWORD, "203.0.113.82").andExpect(status().isTooManyRequests());
		verify(passwordEncoder, never()).matches(any(), any());
	}

	@Test
	void 잘못된실패기록행이주어졌을때_DB에직접삽입하면_CHECK제약이모두거부한다() {
		String validKey = "a".repeat(64);
		assertThatThrownBy(() -> jdbc.update(
				"INSERT INTO ziper.email_login_failures VALUES ('a@example.com', ?, 0, CURRENT_TIMESTAMP, NULL)",
				validKey)).isInstanceOf(DataIntegrityViolationException.class);
		assertThatThrownBy(() -> jdbc.update(
				"INSERT INTO ziper.email_login_failures VALUES ('a@example.com', ?, 6, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP)",
				validKey)).isInstanceOf(DataIntegrityViolationException.class);
		assertThatThrownBy(() -> jdbc.update(
				"INSERT INTO ziper.email_login_failures VALUES ('a@example.com', ?, 4, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP)",
				validKey)).isInstanceOf(DataIntegrityViolationException.class);
		assertThatThrownBy(() -> jdbc.update(
				"INSERT INTO ziper.email_login_failures VALUES ('Upper@example.com', ?, 1, CURRENT_TIMESTAMP, NULL)",
				validKey)).isInstanceOf(DataIntegrityViolationException.class);
		assertThatThrownBy(() -> jdbc.update(
				"INSERT INTO ziper.email_login_failures VALUES (' a@example.com', ?, 1, CURRENT_TIMESTAMP, NULL)",
				validKey)).isInstanceOf(DataIntegrityViolationException.class);
		assertThatThrownBy(() -> jdbc
				.update("INSERT INTO ziper.email_login_failures VALUES ('', ?, 1, CURRENT_TIMESTAMP, NULL)", validKey))
				.isInstanceOf(DataIntegrityViolationException.class);
		assertThatThrownBy(() -> jdbc.update(
				"INSERT INTO ziper.email_login_failures VALUES ('a@example.com', ?, 1, CURRENT_TIMESTAMP, NULL)",
				"a".repeat(63))).isInstanceOf(DataIntegrityViolationException.class);
	}

	@Test
	void 만료경계근처실패기록이주어졌을때_정리작업을실행하면_만료조건을모두충족한행만삭제한다() {
		String key = "b".repeat(64);
		jdbc.update("INSERT INTO ziper.email_login_failures VALUES ('still-recent@example.com', ?, 2, "
				+ "CURRENT_TIMESTAMP - INTERVAL '29 minutes 55 seconds', NULL)", key);
		jdbc.update("INSERT INTO ziper.email_login_failures VALUES ('still-locked@example.com', ?, 5, "
				+ "CURRENT_TIMESTAMP - INTERVAL '31 minutes', CURRENT_TIMESTAMP + INTERVAL '5 minutes')", key);
		jdbc.update("INSERT INTO ziper.email_login_failures VALUES ('expired-unlocked@example.com', ?, 3, "
				+ "CURRENT_TIMESTAMP - INTERVAL '30 minutes 5 seconds', NULL)", key);
		jdbc.update("INSERT INTO ziper.email_login_failures VALUES ('expired-locked@example.com', ?, 5, "
				+ "CURRENT_TIMESTAMP - INTERVAL '30 minutes 5 seconds', CURRENT_TIMESTAMP - INTERVAL '5 seconds')",
				key);

		cleaner.deleteExpiredFailures();

		assertThat(jdbc.queryForList("SELECT email FROM ziper.email_login_failures ORDER BY email", String.class))
				.containsExactly("still-locked@example.com", "still-recent@example.com");
	}

	@Test
	void 로그인실패와만료정리가동시에경합할때_병렬실행하면_교착이나500오류없이무결성을유지한다() throws Exception {
		createUser("race@example.com", "경합회원", false);
		for (int round = 0; round < 3; round++) {
			String ip = "203.0.113." + (100 + round);
			login("race@example.com", WRONG, ip).andExpect(status().isUnauthorized());
			jdbc.update(
					"UPDATE ziper.email_login_failures SET last_failed_at = CURRENT_TIMESTAMP - INTERVAL '31 minutes'");

			ExecutorService executor = Executors.newFixedThreadPool(10);
			CountDownLatch start = new CountDownLatch(1);
			List<Future<Integer>> futures = new ArrayList<>();
			try {
				for (int t = 0; t < 6; t++) {
					Callable<Integer> loginTask = () -> {
						start.await();
						return login("race@example.com", WRONG, ip).andReturn().getResponse().getStatus();
					};
					futures.add(executor.submit(loginTask));
				}
				for (int t = 0; t < 4; t++) {
					Callable<Integer> cleanerTask = () -> {
						start.await();
						cleaner.deleteExpiredFailures();
						return 200;
					};
					futures.add(executor.submit(cleanerTask));
				}
				start.countDown();
				for (Future<Integer> future : futures) {
					int code = future.get(30, TimeUnit.SECONDS);
					assertThat(code).isIn(200, 401, 429);
				}
			} finally {
				executor.shutdownNow();
			}
			Integer attempts = jdbc.queryForObject(
					"SELECT failed_attempts FROM ziper.email_login_failures WHERE email = 'race@example.com'",
					Integer.class);
			assertThat(attempts).isEqualTo(5);
			jdbc.update("DELETE FROM ziper.email_login_failures");
		}
	}

	@Test
	void 전체BMP유니코드문자가주어졌을때_자바소문자변환과PostgreSQL비교하면_이메일정규화제약위반문자를찾는다() throws Exception {
		List<Integer> codePoints = new ArrayList<>();
		List<String> lowered = new ArrayList<>();
		for (int cp = 0x21; cp <= 0xFFFF; cp++) {
			if (Character.isSurrogate((char) cp) || cp == '@' || cp == '.' || cp == '"' || cp == '\\') {
				continue;
			}
			codePoints.add(cp);
			lowered.add(String.valueOf((char) cp).toLowerCase(Locale.ROOT));
		}
		List<Integer> cCollationMismatches = jdbc.query(
				"SELECT cp FROM unnest(?::int[], ?::text[]) AS t(cp, s) WHERE s COLLATE \"C\" <> lower(btrim(s) COLLATE \"C\")",
				(rs, rowNum) -> rs.getInt("cp"), codePoints.toArray(Integer[]::new), lowered.toArray(String[]::new));
		assertThat(cCollationMismatches).isEmpty();

		List<Integer> defaultCollationMismatches = jdbc.query(
				"SELECT cp FROM unnest(?::int[], ?::text[]) AS t(cp, s) WHERE s <> lower(btrim(s))",
				(rs, rowNum) -> rs.getInt("cp"), codePoints.toArray(Integer[]::new), lowered.toArray(String[]::new));

		for (int i = 0; i < defaultCollationMismatches.size(); i++) {
			int codePoint = defaultCollationMismatches.get(i);
			String candidate = String.valueOf((char) codePoint) + "@example.com";
			int status = login(candidate, WRONG, "203.0.113." + (150 + (i % 100))).andReturn().getResponse()
					.getStatus();
			assertThat(status).as("HTTP status for default-collation mismatch U+%04X", codePoint).isIn(400, 401, 429);
		}
	}

	private ResultActions login(String email, String password, String clientIp) throws Exception {
		String body = objectMapper.writeValueAsString(new EmailLoginRequest(email, password));
		return mvc.perform(post(PATH).contentType(MediaType.APPLICATION_JSON).content(body).with(request -> {
			request.setRemoteAddr(PROXY);
			return request;
		}).header("X-Ziper-Edge-Secret", SECRET).header("CF-Connecting-IP", clientIp));
	}

	private void createUser(String email, String nickname, boolean withdrawn) {
		User user = User.createEmailUser(email, passwordEncoder.encode(PASSWORD), nickname, false,
				Instant.now().minusSeconds(60));
		userRepository.save(user);
		if (withdrawn) {
			jdbc.update("UPDATE ziper.users SET status = 'WITHDRAWN' WHERE email = ?", email);
		}
	}
}
