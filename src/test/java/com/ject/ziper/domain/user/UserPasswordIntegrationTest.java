package com.ject.ziper.domain.user;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.ject.ziper.domain.user.dto.ChangePasswordRequest;
import com.ject.ziper.global.persistence.PostgresTestSupport;
import com.ject.ziper.global.security.JwtTokenProvider;

@SpringBootTest
@ActiveProfiles("test")
@AutoConfigureMockMvc
class UserPasswordIntegrationTest extends PostgresTestSupport {
	private static final String CHANGE_PASSWORD = "/api/v1/users/me/password";
	private static final String EMAIL_LOGIN = "/api/v1/auth/email/login";
	private static final String EMAIL = "member@example.com";
	private static final String CURRENT_PASSWORD = "OldPassword1!";
	private static final String NEW_PASSWORD = "NewPassword2@";

	@Autowired
	private MockMvc mvc;
	@Autowired
	private JdbcTemplate jdbc;
	@Autowired
	private ObjectMapper mapper;
	@Autowired
	private PasswordEncoder passwordEncoder;
	@Autowired
	private JwtTokenProvider tokens;

	@BeforeEach
	@AfterEach
	void clear() {
		jdbc.update("DELETE FROM ziper.users");
		jdbc.update("DELETE FROM ziper.oauth_users");
	}

	@Test
	void 이메일가입회원이주어졌을때_비밀번호를변경하면_새비밀번호로만로그인되고기존세션은유지된다() throws Exception {
		long userId = insertEmailUser(EMAIL, CURRENT_PASSWORD, "이메일회원");
		String originalHash = passwordHashOf(userId);
		jdbc.update("INSERT INTO ziper.sessions (user_id, user_agent, token_hash) VALUES (?, ?, ?)", userId,
				"ziper-ios", "existing-session-hash");

		performChangePassword(tokens.issueAccessToken(userId), CURRENT_PASSWORD, NEW_PASSWORD)
				.andExpect(status().isNoContent()).andExpect(header().string("Cache-Control", "no-store"));

		String updatedHash = passwordHashOf(userId);
		assertThat(updatedHash).startsWith("{bcrypt}").isNotEqualTo(originalHash).doesNotContain(NEW_PASSWORD);
		assertThat(passwordEncoder.matches(NEW_PASSWORD, updatedHash)).isTrue();
		assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM ziper.sessions WHERE user_id = ?", Integer.class, userId))
				.isOne();

		mvc.perform(post(EMAIL_LOGIN).contentType("application/json").content(loginBody(EMAIL, CURRENT_PASSWORD)))
				.andExpect(status().isUnauthorized()).andExpect(jsonPath("$.code").value("UNAUTHORIZED"));

		mvc.perform(post(EMAIL_LOGIN).contentType("application/json").content(loginBody(EMAIL, NEW_PASSWORD)))
				.andExpect(status().isOk()).andExpect(jsonPath("$.accessToken").isNotEmpty())
				.andExpect(jsonPath("$.refreshToken").isNotEmpty());
	}

	@Test
	void 소셜전용회원이주어졌을때_비밀번호변경을요청하면_400전용오류로거부한다() throws Exception {
		long userId = insertSocialUser("social@example.com", "소셜회원");

		performChangePassword(tokens.issueAccessToken(userId), CURRENT_PASSWORD, NEW_PASSWORD)
				.andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.code").value("PASSWORD_CHANGE_NOT_SUPPORTED"));

		assertThat(passwordHashOf(userId)).isNull();
	}

	@ParameterizedTest
	@ValueSource(strings = {"WrongPassword1!", "", "   ",
			"aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa"})
	void 현재비밀번호가일치하지않을때_변경을요청하면_400불일치오류로거부한다(String wrongPassword) throws Exception {
		long userId = insertEmailUser(EMAIL, CURRENT_PASSWORD, "이메일회원");
		String originalHash = passwordHashOf(userId);

		performChangePassword(tokens.issueAccessToken(userId), wrongPassword, NEW_PASSWORD)
				.andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("CURRENT_PASSWORD_MISMATCH"));

		assertThat(passwordHashOf(userId)).isEqualTo(originalHash);
	}

	@Test
	void 현재비밀번호를5회틀렸을때_변경을요청하면_30분동안429로거부하고올바른비밀번호도막는다() throws Exception {
		long userId = insertEmailUser(EMAIL, CURRENT_PASSWORD, "이메일회원");
		String originalHash = passwordHashOf(userId);
		String accessToken = tokens.issueAccessToken(userId);

		for (int attempt = 1; attempt < 5; attempt++) {
			performChangePassword(accessToken, "WrongPassword1!", NEW_PASSWORD).andExpect(status().isBadRequest())
					.andExpect(jsonPath("$.code").value("CURRENT_PASSWORD_MISMATCH"));
		}
		performChangePassword(accessToken, "WrongPassword1!", NEW_PASSWORD).andExpect(status().isTooManyRequests())
				.andExpect(jsonPath("$.code").value("PASSWORD_ATTEMPTS_EXCEEDED"))
				.andExpect(jsonPath("$.detail").value("비밀번호 최대 입력 횟수를 초과했습니다. 30분 후 다시 시도해 주세요."));
		assertThat(jdbc.queryForObject(
				"SELECT locked_until > last_failed_at + INTERVAL '29 minutes' FROM ziper.password_failures WHERE user_id = ?",
				Boolean.class, userId)).isTrue();

		performChangePassword(accessToken, CURRENT_PASSWORD, NEW_PASSWORD).andExpect(status().isTooManyRequests())
				.andExpect(jsonPath("$.code").value("PASSWORD_ATTEMPTS_EXCEEDED"));
		assertThat(passwordHashOf(userId)).isEqualTo(originalHash);

		jdbc.update("UPDATE ziper.password_failures SET locked_until = now() - INTERVAL '1 second' WHERE user_id = ?",
				userId);
		performChangePassword(accessToken, CURRENT_PASSWORD, NEW_PASSWORD).andExpect(status().isNoContent());
		assertThat(passwordEncoder.matches(NEW_PASSWORD, passwordHashOf(userId))).isTrue();
		assertThat(failureRows(userId)).isZero();
	}

	@Test
	void 오입력후현재비밀번호를맞혔을때_다시틀리면_횟수를처음부터센다() throws Exception {
		long userId = insertEmailUser(EMAIL, CURRENT_PASSWORD, "이메일회원");
		String accessToken = tokens.issueAccessToken(userId);
		for (int attempt = 1; attempt < 5; attempt++) {
			performChangePassword(accessToken, "WrongPassword1!", NEW_PASSWORD).andExpect(status().isBadRequest());
		}

		performChangePassword(accessToken, CURRENT_PASSWORD, CURRENT_PASSWORD).andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.code").value("SAME_AS_CURRENT_PASSWORD"));
		assertThat(failureRows(userId)).isZero();

		performChangePassword(accessToken, "WrongPassword1!", NEW_PASSWORD).andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.code").value("CURRENT_PASSWORD_MISMATCH"));
		assertThat(jdbc.queryForObject("SELECT failed_attempts FROM ziper.password_failures WHERE user_id = ?",
				Integer.class, userId)).isOne();
	}

	@Test
	void 마지막오입력후30분이지났을때_다시틀리면_횟수를초기화해센다() throws Exception {
		long userId = insertEmailUser(EMAIL, CURRENT_PASSWORD, "이메일회원");
		jdbc.update("INSERT INTO ziper.password_failures (user_id, failed_attempts, last_failed_at) "
				+ "VALUES (?, 4, now() - INTERVAL '31 minutes')", userId);

		performChangePassword(tokens.issueAccessToken(userId), "WrongPassword1!", NEW_PASSWORD)
				.andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("CURRENT_PASSWORD_MISMATCH"));
		assertThat(jdbc.queryForObject("SELECT failed_attempts FROM ziper.password_failures WHERE user_id = ?",
				Integer.class, userId)).isOne();
	}

	@ParameterizedTest
	@ValueSource(strings = {"", "abcd123", "abcdefgh!", "12345678!", "abcd1234", "abcd 1234!", "비밀번호abc1!",
			"a1!aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa"})
	void 새비밀번호가규칙을위반할때_변경을요청하면_400비밀번호오류로거부한다(String invalidNewPassword) throws Exception {
		long userId = insertEmailUser(EMAIL, CURRENT_PASSWORD, "이메일회원");
		String originalHash = passwordHashOf(userId);

		performChangePassword(tokens.issueAccessToken(userId), CURRENT_PASSWORD, invalidNewPassword)
				.andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("INVALID_PASSWORD"));

		assertThat(passwordHashOf(userId)).isEqualTo(originalHash);
	}

	@Test
	void 새비밀번호가현재비밀번호와같을때_변경을요청하면_400동일비밀번호오류로거부한다() throws Exception {
		long userId = insertEmailUser(EMAIL, CURRENT_PASSWORD, "이메일회원");
		String originalHash = passwordHashOf(userId);

		performChangePassword(tokens.issueAccessToken(userId), CURRENT_PASSWORD, CURRENT_PASSWORD)
				.andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("SAME_AS_CURRENT_PASSWORD"));

		assertThat(passwordHashOf(userId)).isEqualTo(originalHash);
	}

	@Test
	void 필수필드가누락된요청이주어졌을때_비밀번호변경을요청하면_400요청오류로거부한다() throws Exception {
		long userId = insertEmailUser(EMAIL, CURRENT_PASSWORD, "이메일회원");
		String accessToken = tokens.issueAccessToken(userId);

		mvc.perform(patch(CHANGE_PASSWORD).header("Authorization", "Bearer " + accessToken)
				.contentType("application/json").content("{\"currentPassword\":\"" + CURRENT_PASSWORD + "\"}"))
				.andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("INVALID_REQUEST"));

		mvc.perform(patch(CHANGE_PASSWORD).header("Authorization", "Bearer " + accessToken)
				.contentType("application/json").content("{\"newPassword\":\"" + NEW_PASSWORD + "\"}"))
				.andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("INVALID_REQUEST"));
	}

	@Test
	void 미인증이거나탈퇴한회원이주어졌을때_비밀번호변경을요청하면_401로거부한다() throws Exception {
		long userId = insertEmailUser(EMAIL, CURRENT_PASSWORD, "탈퇴예정");
		String accessToken = tokens.issueAccessToken(userId);
		String refreshToken = tokens.issueRefreshToken(userId);

		mvc.perform(patch(CHANGE_PASSWORD).contentType("application/json")
				.content(changeBody(CURRENT_PASSWORD, NEW_PASSWORD))).andExpect(status().isUnauthorized())
				.andExpect(jsonPath("$.code").value("UNAUTHORIZED"));

		performChangePassword(refreshToken, CURRENT_PASSWORD, NEW_PASSWORD).andExpect(status().isUnauthorized())
				.andExpect(jsonPath("$.code").value("UNAUTHORIZED"));

		jdbc.update("UPDATE ziper.users SET status = 'WITHDRAWN' WHERE id = ?", userId);
		performChangePassword(accessToken, CURRENT_PASSWORD, NEW_PASSWORD).andExpect(status().isUnauthorized())
				.andExpect(jsonPath("$.code").value("UNAUTHORIZED"));
	}

	@Test
	void 비밀번호변경요청객체가주어졌을때_문자열로변환하면_비밀번호원문을노출하지않는다() {
		ChangePasswordRequest request = new ChangePasswordRequest(CURRENT_PASSWORD, NEW_PASSWORD);

		assertThat(request.toString()).doesNotContain(CURRENT_PASSWORD).doesNotContain(NEW_PASSWORD);
	}

	private ResultActions performChangePassword(String token, String currentPassword, String newPassword)
			throws Exception {
		return mvc.perform(patch(CHANGE_PASSWORD).header("Authorization", "Bearer " + token)
				.contentType("application/json").content(changeBody(currentPassword, newPassword)));
	}

	private String changeBody(String currentPassword, String newPassword) throws Exception {
		return mapper.writeValueAsString(
				mapper.createObjectNode().put("currentPassword", currentPassword).put("newPassword", newPassword));
	}

	private String loginBody(String email, String password) throws Exception {
		return mapper.writeValueAsString(mapper.createObjectNode().put("email", email).put("password", password));
	}

	private long insertEmailUser(String email, String rawPassword, String nickname) {
		return jdbc.queryForObject(
				"INSERT INTO ziper.users (email, password_hash, nickname) VALUES (?, ?, ?) RETURNING id", Long.class,
				email, passwordEncoder.encode(rawPassword), nickname);
	}

	private long insertSocialUser(String email, String nickname) {
		long oauthId = jdbc.queryForObject(
				"INSERT INTO ziper.oauth_users (provider, provider_id) VALUES ('KAKAO', 'kakao-123') RETURNING id",
				Long.class);
		return jdbc.queryForObject(
				"INSERT INTO ziper.users (email, nickname, oauth_connect) VALUES (?, ?, ?) RETURNING id", Long.class,
				email, nickname, oauthId);
	}

	private int failureRows(long userId) {
		return jdbc.queryForObject("SELECT COUNT(*) FROM ziper.password_failures WHERE user_id = ?", Integer.class,
				userId);
	}

	private String passwordHashOf(long userId) {
		return jdbc.queryForObject("SELECT password_hash FROM ziper.users WHERE id = ?", String.class, userId);
	}
}
