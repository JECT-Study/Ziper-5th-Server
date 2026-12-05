package com.ject.ziper.domain.auth;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.clearInvocations;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.List;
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
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import com.ject.ziper.domain.auth.service.EmailLoginFailureCleaner;
import com.ject.ziper.domain.board.repository.ProductBoardRepository;
import com.ject.ziper.domain.auth.repository.SessionRepository;
import com.ject.ziper.domain.user.entity.User;
import com.ject.ziper.domain.user.repository.OAuthUserRepository;
import com.ject.ziper.domain.user.repository.UserRepository;
import com.ject.ziper.global.persistence.PostgresTestSupport;

@SpringBootTest(properties = {"app.security.client-ip.trust-cf-connecting-ip=true",
		"app.security.client-ip.trusted-proxy-cidrs=127.0.0.0/8,::1/128,172.16.0.0/12",
		"app.security.client-ip.proxy-secret=0123456789abcdef0123456789abcdef"})
@ActiveProfiles("test")
@AutoConfigureMockMvc
class EmailLoginLockoutIntegrationTest extends PostgresTestSupport {
	private static final String PATH = "/api/v1/auth/email/login";
	private static final String SECRET = "0123456789abcdef0123456789abcdef";
	private static final String EMAIL = "member@example.com";
	private static final String PASSWORD = "valid123!";
	private static final String WRONG = "wrong123!";
	private static final String PROXY = "172.18.0.2";
	private static final String LOCK_MESSAGE = "비밀번호 최대 입력 횟수를 초과했습니다. 30분 후 다시 시도해 주세요.";

	@Autowired
	private MockMvc mvc;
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
		createUser(EMAIL, "회원A");
	}

	@Test
	void 같은이메일과IP로다섯번틀렸을때_로그인하면_다섯번째부터429로거부하고해시비교를생략한다() throws Exception {
		failures(EMAIL, "203.0.113.20", 4);
		login(EMAIL, WRONG, "203.0.113.20").andExpect(status().isTooManyRequests())
				.andExpect(jsonPath("$.code").value("LOGIN_ATTEMPTS_EXCEEDED"))
				.andExpect(jsonPath("$.detail").value(LOCK_MESSAGE));
		clearInvocations(passwordEncoder);
		login(EMAIL, PASSWORD, "203.0.113.20").andExpect(status().isTooManyRequests());
		login(EMAIL, WRONG, "203.0.113.20").andExpect(status().isTooManyRequests());
		verify(passwordEncoder, never()).matches(any(), any());
		assertThat(jdbc.queryForObject("SELECT failed_attempts FROM ziper.email_login_failures", Integer.class))
				.isEqualTo(5);
		assertThat(jdbc.queryForObject("SELECT requester_key FROM ziper.email_login_failures", String.class))
				.matches("[0-9a-f]{64}");
		Instant lockedUntil = jdbc
				.queryForObject("SELECT locked_until FROM ziper.email_login_failures", OffsetDateTime.class)
				.toInstant();
		assertThat(lockedUntil).isAfter(Instant.now().plusSeconds(29 * 60))
				.isBefore(Instant.now().plusSeconds(31 * 60));
	}

	@Test
	void 한곳이잠겼을때_다른IP나다른이메일로로그인하면_정상로그인한다() throws Exception {
		createUser("other@example.com", "회원B");
		failures(EMAIL, "203.0.113.10", 5);
		login(EMAIL, PASSWORD, "203.0.113.10").andExpect(status().isTooManyRequests());
		login(EMAIL, PASSWORD, "203.0.113.11").andExpect(status().isOk());
		login("other@example.com", PASSWORD, "203.0.113.10").andExpect(status().isOk());
	}

	@Test
	void 미가입이메일과OAuth전용계정이주어졌을때_반복실패하면_같은방식으로잠근다() throws Exception {
		createUser("oauth@example.com", "회원C");
		jdbc.update("UPDATE ziper.users SET password_hash = NULL WHERE email = 'oauth@example.com'");
		for (String email : List.of("missing@example.com", "oauth@example.com")) {
			failures(email, "203.0.113.30", 4);
			login(email, WRONG, "203.0.113.30").andExpect(status().isTooManyRequests());
			clearInvocations(passwordEncoder);
			login(email, WRONG, "203.0.113.30").andExpect(status().isTooManyRequests());
			verify(passwordEncoder, never()).matches(any(), any());
		}
	}

	@Test
	void 다섯번미만실패뒤성공했을때_이어서틀리면_횟수를처음부터센다() throws Exception {
		failures(EMAIL, "203.0.113.40", 4);
		login(EMAIL, PASSWORD, "203.0.113.40").andExpect(status().isOk());
		assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM ziper.email_login_failures", Integer.class)).isZero();
		failures(EMAIL, "203.0.113.40", 4);
	}

	@Test
	void 잠금후삼십분이지났을때_로그인하면_횟수를초기화한다() throws Exception {
		failures(EMAIL, "203.0.113.50", 5);
		age(31);
		login(EMAIL, WRONG, "203.0.113.50").andExpect(status().isUnauthorized());
		assertThat(jdbc.queryForObject("SELECT failed_attempts FROM ziper.email_login_failures", Integer.class))
				.isEqualTo(1);
		assertThat(jdbc.queryForObject("SELECT locked_until FROM ziper.email_login_failures", OffsetDateTime.class))
				.isNull();
		login(EMAIL, PASSWORD, "203.0.113.50").andExpect(status().isOk());
		assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM ziper.email_login_failures", Integer.class)).isZero();
	}

	@Test
	void 잠기지않은실패뒤삼십분이지났을때_다시틀리면_첫번째실패로센다() throws Exception {
		failures(EMAIL, "203.0.113.60", 4);
		age(31);
		login(EMAIL, WRONG, "203.0.113.60").andExpect(status().isUnauthorized());
		assertThat(jdbc.queryForObject("SELECT failed_attempts FROM ziper.email_login_failures", Integer.class))
				.isEqualTo(1);
	}

	@Test
	void 신뢰하지않는직전홉이IP헤더를바꿔보냈을때_다섯번틀리면_직전홉기준으로잠근다() throws Exception {
		for (int i = 1; i <= 5; i++) {
			var result = mvc.perform(base(EMAIL, WRONG).with(request -> {
				request.setRemoteAddr("198.51.100.50");
				return request;
			}).header("X-Ziper-Edge-Secret", SECRET).header("CF-Connecting-IP", "198.51.100." + i));
			result.andExpect(status().is(i < 5 ? 401 : 429));
		}
	}

	@Test
	void 신뢰프록시에서공유비밀없이IP헤더를바꿔보냈을때_다섯번틀리면_직전홉기준으로잠근다() throws Exception {
		for (int i = 1; i <= 5; i++) {
			var builder = base(EMAIL, WRONG).with(request -> {
				request.setRemoteAddr(PROXY);
				return request;
			}).header("CF-Connecting-IP", "198.51.100." + i);
			mvc.perform(builder).andExpect(status().is(i < 5 ? 401 : 429));
		}
	}

	@Test
	void 유효한공유비밀로중복헤더나XForwardedFor를바꿔보냈을때_다섯번틀리면_직전홉기준으로잠근다() throws Exception {
		for (int i = 1; i <= 5; i++) {
			var builder = base(EMAIL, WRONG).with(request -> {
				request.setRemoteAddr(PROXY);
				return request;
			}).header("X-Ziper-Edge-Secret", SECRET).header("CF-Connecting-IP", "198.51.100." + i, "198.51.101." + i)
					.header("X-Forwarded-For", "198.51.102." + i);
			mvc.perform(builder).andExpect(status().is(i < 5 ? 401 : 429));
		}
	}

	@Test
	void 같은IPv6대역에서호스트비트를바꿔보냈을때_다섯번틀리면_64비트버킷으로잠근다() throws Exception {
		for (int i = 1; i <= 5; i++) {
			login(EMAIL, WRONG, "2001:db8:abcd:1234::" + Integer.toHexString(i))
					.andExpect(status().is(i < 5 ? 401 : 429));
		}
	}

	@Test
	void 같은이메일과IP로동시에틀렸을때_요청을보내면_직렬화해다섯번까지만해시를비교한다() throws Exception {
		clearInvocations(passwordEncoder);
		int requests = 8;
		ExecutorService executor = Executors.newFixedThreadPool(requests);
		CountDownLatch start = new CountDownLatch(1);
		List<Future<Integer>> futures = new ArrayList<>();
		try {
			for (int i = 0; i < requests; i++) {
				Callable<Integer> task = () -> {
					start.await();
					return login(EMAIL, WRONG, "203.0.113.70").andReturn().getResponse().getStatus();
				};
				futures.add(executor.submit(task));
			}
			start.countDown();
			List<Integer> statuses = new ArrayList<>();
			for (Future<Integer> future : futures) {
				statuses.add(future.get(30, TimeUnit.SECONDS));
			}
			assertThat(statuses.stream().filter(code -> code == 401).count()).isEqualTo(4);
			assertThat(statuses.stream().filter(code -> code == 429).count()).isEqualTo(4);
		} finally {
			executor.shutdownNow();
		}
		assertThat(jdbc.queryForObject("SELECT failed_attempts FROM ziper.email_login_failures", Integer.class))
				.isEqualTo(5);
		verify(passwordEncoder, times(5)).matches(any(), any());
	}

	@Test
	void 만료된실패기록이많을때_정리하면_만료기록만배치로삭제한다() {
		String key = "a".repeat(64);
		for (int i = 0; i < 105; i++) {
			jdbc.update(
					"INSERT INTO ziper.email_login_failures (email, requester_key, failed_attempts, last_failed_at) "
							+ "VALUES (?, ?, 1, CURRENT_TIMESTAMP - INTERVAL '31 minutes')",
					"old" + i + "@example.com", key);
		}
		jdbc.update("INSERT INTO ziper.email_login_failures VALUES ('locked@example.com', ?, 5, CURRENT_TIMESTAMP, "
				+ "CURRENT_TIMESTAMP + INTERVAL '30 minutes')", key);
		jdbc.update(
				"INSERT INTO ziper.email_login_failures VALUES ('recent@example.com', ?, 1, CURRENT_TIMESTAMP, NULL)",
				key);

		cleaner.deleteExpiredFailures();

		assertThat(jdbc.queryForList("SELECT email FROM ziper.email_login_failures ORDER BY email", String.class))
				.containsExactly("locked@example.com", "recent@example.com");
	}

	private void failures(String email, String clientIp, int times) throws Exception {
		for (int i = 1; i <= times; i++) {
			login(email, WRONG, clientIp).andExpect(status().is(i < 5 ? 401 : 429));
		}
	}

	private ResultActions login(String email, String password, String clientIp) throws Exception {
		return mvc.perform(base(email, password).with(request -> {
			request.setRemoteAddr(PROXY);
			return request;
		}).header("X-Ziper-Edge-Secret", SECRET).header("CF-Connecting-IP", clientIp));
	}

	private MockHttpServletRequestBuilder base(String email, String password) {
		return post(PATH).contentType(MediaType.APPLICATION_JSON)
				.content("{\"email\":\"%s\",\"password\":\"%s\"}".formatted(email, password));
	}

	private void createUser(String email, String nickname) {
		userRepository.save(User.createEmailUser(email, passwordEncoder.encode(PASSWORD), nickname, false,
				Instant.now().minusSeconds(60)));
	}

	private void age(int minutes) {
		jdbc.update("UPDATE ziper.email_login_failures SET last_failed_at = last_failed_at - ? * INTERVAL '1 minute', "
				+ "locked_until = locked_until - ? * INTERVAL '1 minute'", minutes, minutes);
	}
}
