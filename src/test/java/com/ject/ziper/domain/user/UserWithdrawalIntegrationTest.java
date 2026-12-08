package com.ject.ziper.domain.user;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.sql.Timestamp;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

import com.ject.ziper.domain.auth.entity.Session;
import com.ject.ziper.domain.auth.repository.SessionRepository;
import com.ject.ziper.global.persistence.PostgresTestSupport;
import com.ject.ziper.global.security.JwtTokenProvider;

@SpringBootTest(properties = {"app.mail.enabled=true", "app.mail.from=developer@example.com",
		"app.mail.code-secret-base64=MDEyMzQ1Njc4OTAxMjM0NTY3ODkwMTIzNDU2Nzg5MDE=", "spring.mail.host=localhost"})
@ActiveProfiles("test")
@AutoConfigureMockMvc
class UserWithdrawalIntegrationTest extends PostgresTestSupport {
	private static final String ME_PATH = "/api/v1/users/me";
	private static final String EMAIL = "Withdraw.Member@Example.com";

	@Autowired
	private MockMvc mvc;

	@Autowired
	private JdbcTemplate jdbc;

	@Autowired
	private JwtTokenProvider jwtTokenProvider;

	@Autowired
	private SessionRepository sessionRepository;

	@MockitoBean
	private JavaMailSender mailSender;

	@BeforeEach
	void setUp() {
		clearDatabase();
	}

	@AfterEach
	void tearDown() {
		clearDatabase();
	}

	@Test
	void 인증토큰이없는요청_회원탈퇴를호출하면_401이다() throws Exception {
		mvc.perform(delete(ME_PATH).contentType(MediaType.APPLICATION_JSON).content("{\"reason\":\"RARELY_USED\"}"))
				.andExpect(status().isUnauthorized());
	}

	@Test
	void 데이터가있는이메일회원_탈퇴하면_회원과종속데이터를영구삭제하고파일소유자만비운다() throws Exception {
		Long userId = insertUser(EMAIL, null);
		Long otherUserId = insertUser("other@example.com", null);
		Long boardId = insertBoard(userId);
		Long cardId = insertCard(userId);
		jdbc.update("INSERT INTO ziper.product_board_card (board_id, card_id) VALUES (?, ?)", boardId, cardId);
		Long tagId = jdbc.queryForObject("INSERT INTO ziper.tags (title, user_id) VALUES ('데이트', ?) RETURNING id",
				Long.class, userId);
		jdbc.update("INSERT INTO ziper.product_card_tags (card_id, tag_id) VALUES (?, ?)", cardId, tagId);
		Long fileId = jdbc.queryForObject("""
				INSERT INTO ziper.files (storage_key, owner_user_id, original_filename, content_type, file_size)
				VALUES ('thumbnails/withdraw.webp', ?, 'a.webp', 'image/webp', 10) RETURNING id
				""", Long.class, userId);
		sessionRepository.save(Session.create(userId, "test", "hash-" + userId));
		Long otherBoardId = insertBoard(otherUserId);

		withdraw(userId, "{\"reason\":\"HARD_TO_USE\",\"reasonDetail\":\"무시되는 입력\"}").andExpect(status().isNoContent());

		assertThat(count("SELECT COUNT(*) FROM ziper.users WHERE id = ?", userId)).isZero();
		assertThat(count("SELECT COUNT(*) FROM ziper.product_boards WHERE user_id = ?", userId)).isZero();
		assertThat(count("SELECT COUNT(*) FROM ziper.product_cards WHERE user_id = ?", userId)).isZero();
		assertThat(count("SELECT COUNT(*) FROM ziper.product_board_card WHERE board_id = ?", boardId)).isZero();
		assertThat(count("SELECT COUNT(*) FROM ziper.tags WHERE user_id = ?", userId)).isZero();
		assertThat(count("SELECT COUNT(*) FROM ziper.sessions WHERE user_id = ?", userId)).isZero();
		assertThat(jdbc.queryForObject("SELECT owner_user_id FROM ziper.files WHERE id = ?", Long.class, fileId))
				.isNull();
		assertThat(count("SELECT COUNT(*) FROM ziper.product_boards WHERE id = ?", otherBoardId)).isOne();

		Map<String, Object> reason = jdbc.queryForMap("SELECT * FROM ziper.withdrawal_reasons");
		assertThat(reason).containsOnlyKeys("id", "reason", "reason_detail", "withdrawn_at");
		assertThat(reason.get("reason")).isEqualTo("HARD_TO_USE");
		assertThat(reason.get("reason_detail")).isNull();

		List<String> hashes = jdbc.queryForList("SELECT identifier_hash FROM ziper.withdrawn_identities", String.class);
		assertThat(hashes).hasSize(1);
		assertThat(hashes.getFirst()).matches("[0-9a-f]{64}").doesNotContainIgnoringCase("withdraw");
		Instant blockedUntil = jdbc
				.queryForObject("SELECT blocked_until FROM ziper.withdrawn_identities", Timestamp.class).toInstant();
		assertThat(blockedUntil).isBetween(Instant.now().plus(23, ChronoUnit.HOURS),
				Instant.now().plus(25, ChronoUnit.HOURS));
	}

	@Test
	void 탈퇴한회원의토큰_다시호출하면_AccessToken과RefreshToken이모두401이다() throws Exception {
		Long userId = insertUser(EMAIL, null);
		String refreshToken = jwtTokenProvider.issueRefreshToken(userId);
		sessionRepository.save(Session.create(userId, "test", jwtTokenProvider.hashToken(refreshToken)));
		String accessToken = jwtTokenProvider.issueAccessToken(userId);

		withdraw(userId, "{\"reason\":\"RARELY_USED\"}").andExpect(status().isNoContent());

		mvc.perform(get("/api/v1/home").header(HttpHeaders.AUTHORIZATION, "Bearer " + accessToken))
				.andExpect(status().isUnauthorized());
		withdraw(userId, "{\"reason\":\"RARELY_USED\"}").andExpect(status().isUnauthorized());
		mvc.perform(post("/api/v1/auth/reissue").contentType(MediaType.APPLICATION_JSON)
				.content("{\"refreshToken\":\"" + refreshToken + "\"}")).andExpect(status().isUnauthorized());
	}

	@Test
	void 기타사유와직접입력_탈퇴하면_앞뒤공백을제거해익명으로저장한다() throws Exception {
		Long userId = insertUser(EMAIL, null);

		withdraw(userId, "{\"reason\":\"OTHER\",\"reasonDetail\":\"  필요한 기능이 없어 사용하지 않아요  \"}")
				.andExpect(status().isNoContent());

		assertThat(jdbc.queryForObject("SELECT reason_detail FROM ziper.withdrawal_reasons", String.class))
				.isEqualTo("필요한 기능이 없어 사용하지 않아요");
	}

	@Test
	void 사유가없거나잘못된요청_탈퇴하면_400이고회원은남는다() throws Exception {
		Long userId = insertUser(EMAIL, null);

		for (String body : List.of("{}", "{\"reason\":\"UNKNOWN\"}", "{\"reason\":\"OTHER\"}",
				"{\"reason\":\"OTHER\",\"reasonDetail\":\"   \"}",
				"{\"reason\":\"OTHER\",\"reasonDetail\":\"" + "가".repeat(101) + "\"}")) {
			withdraw(userId, body).andExpect(status().isBadRequest())
					.andExpect(jsonPath("$.code").value("INVALID_REQUEST"));
		}

		assertThat(count("SELECT COUNT(*) FROM ziper.users WHERE id = ?", userId)).isOne();
		assertThat(count("SELECT COUNT(*) FROM ziper.withdrawal_reasons", null)).isZero();
	}

	@Test
	void 기타사유가딱100자_탈퇴하면_성공한다() throws Exception {
		Long userId = insertUser(EMAIL, null);

		withdraw(userId, "{\"reason\":\"OTHER\",\"reasonDetail\":\"" + "가".repeat(100) + "\"}")
				.andExpect(status().isNoContent());
	}

	@Test
	void 소셜회원_탈퇴하면_소셜연동행도삭제하고이메일과소셜식별자를모두제한한다() throws Exception {
		Long oauthId = jdbc.queryForObject(
				"INSERT INTO ziper.oauth_users (provider, provider_id) VALUES ('KAKAO', 'kakao-withdraw') RETURNING id",
				Long.class);
		Long userId = insertUser("kakao@example.com", oauthId);

		withdraw(userId, "{\"reason\":\"INCONVENIENT_SAVING\"}").andExpect(status().isNoContent());

		assertThat(count("SELECT COUNT(*) FROM ziper.oauth_users WHERE id = ?", oauthId)).isZero();
		assertThat(count("SELECT COUNT(*) FROM ziper.withdrawn_identities", null)).isEqualTo(2);
	}

	@Test
	void 탈퇴한이메일_24시간안에인증번호를요청하면_대소문자와무관하게403이고만료후에는발급된다() throws Exception {
		Long userId = insertUser(EMAIL, null);
		withdraw(userId, "{\"reason\":\"RARELY_USED\"}").andExpect(status().isNoContent());

		requestVerification("withdraw.member@example.com").andExpect(status().isForbidden())
				.andExpect(jsonPath("$.code").value("REJOIN_RESTRICTED"))
				.andExpect(jsonPath("$.detail").value("탈퇴 후 24시간 이내에는 동일한 계정으로 재가입할 수 없습니다."));
		requestVerification("WITHDRAW.MEMBER@EXAMPLE.COM").andExpect(status().isForbidden());
		requestVerification("someone.else@example.com").andExpect(status().isCreated());

		jdbc.update("UPDATE ziper.withdrawn_identities SET blocked_until = CURRENT_TIMESTAMP - INTERVAL '1 second'");
		requestVerification("withdraw.member@example.com").andExpect(status().isCreated());
	}

	private ResultActions withdraw(Long userId, String body) throws Exception {
		return mvc.perform(
				delete(ME_PATH).header(HttpHeaders.AUTHORIZATION, "Bearer " + jwtTokenProvider.issueAccessToken(userId))
						.contentType(MediaType.APPLICATION_JSON).content(body));
	}

	private ResultActions requestVerification(String email) throws Exception {
		return mvc.perform(post("/api/v1/auth/email/verifications").contentType(MediaType.APPLICATION_JSON)
				.content("{\"email\":\"" + email + "\"}"));
	}

	private Integer count(String sql, Long id) {
		return id == null ? jdbc.queryForObject(sql, Integer.class) : jdbc.queryForObject(sql, Integer.class, id);
	}

	private Long insertUser(String email, Long oauthConnectId) {
		return jdbc.queryForObject("""
				INSERT INTO ziper.users (email, password_hash, nickname, status, oauth_connect)
				VALUES (?, ?, ?, 'ACTIVE', ?) RETURNING id
				""", Long.class, email, oauthConnectId == null ? "$2a$10$hash" : null,
				"탈퇴" + Math.abs(email.hashCode() % 100000), oauthConnectId);
	}

	private Long insertBoard(Long userId) {
		return jdbc.queryForObject(
				"INSERT INTO ziper.product_boards (user_id, name, modifiable) VALUES (?, '기본 보드', FALSE) RETURNING id",
				Long.class, userId);
	}

	private Long insertCard(Long userId) {
		return jdbc.queryForObject("""
				INSERT INTO ziper.product_cards (user_id, product_url, product_title, price, fallback_icon,
				                                 metadata_source, image_status)
				VALUES (?, 'https://www.musinsa.com/products/7777', '상품', 1000, 'TOP', 'MANUAL', 'NONE')
				RETURNING id
				""", Long.class, userId);
	}

	private void clearDatabase() {
		jdbc.update("DELETE FROM ziper.withdrawn_identities");
		jdbc.update("DELETE FROM ziper.withdrawal_reasons");
		jdbc.update("DELETE FROM ziper.auth_codes");
		jdbc.update("DELETE FROM ziper.email_verification_failures");
		jdbc.update("DELETE FROM ziper.product_board_card");
		jdbc.update("DELETE FROM ziper.product_card_tags");
		jdbc.update("DELETE FROM ziper.user_card_events");
		jdbc.update("DELETE FROM ziper.image_mirror_jobs");
		jdbc.update("DELETE FROM ziper.product_cards");
		jdbc.update("DELETE FROM ziper.product_link_reports");
		jdbc.update("DELETE FROM ziper.product_links");
		jdbc.update("DELETE FROM ziper.product_boards");
		jdbc.update("DELETE FROM ziper.files");
		jdbc.update("DELETE FROM ziper.tags WHERE user_id IS NOT NULL");
		jdbc.update("DELETE FROM ziper.sessions");
		jdbc.update("DELETE FROM ziper.users");
		jdbc.update("DELETE FROM ziper.oauth_users");
	}
}
