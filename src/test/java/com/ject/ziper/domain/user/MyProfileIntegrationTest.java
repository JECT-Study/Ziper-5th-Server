package com.ject.ziper.domain.user;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.ject.ziper.global.persistence.PostgresTestSupport;
import com.ject.ziper.global.security.JwtTokenProvider;

@SpringBootTest
@ActiveProfiles("test")
@AutoConfigureMockMvc
class MyProfileIntegrationTest extends PostgresTestSupport {
	private static final String ME_PATH = "/api/v1/users/me";
	private static final String NICKNAME_PATH = "/api/v1/users/me/nickname";
	private static final Instant AGREED_AT = Instant.parse("2026-11-21T06:00:00Z");

	@Autowired
	private MockMvc mvc;

	@Autowired
	private ObjectMapper objectMapper;

	@Autowired
	private JdbcTemplate jdbc;

	@Autowired
	private JwtTokenProvider jwtTokenProvider;

	@BeforeEach
	void setUp() {
		clearDatabase();
	}

	@AfterEach
	void tearDown() {
		clearDatabase();
	}

	@Test
	void 인증토큰이없는요청_내정보조회와닉네임변경을호출하면_401을반환한다() throws Exception {
		mvc.perform(get(ME_PATH)).andExpect(status().isUnauthorized());
		mvc.perform(patch(NICKNAME_PATH).contentType(MediaType.APPLICATION_JSON).content("{\"nickname\":\"감자\"}"))
				.andExpect(status().isUnauthorized());
	}

	@Test
	void 마케팅에동의한이메일가입회원_내정보를조회하면_이메일유형과비밀번호보유와약관동의상태를캐시없이반환한다() throws Exception {
		Long userId = insertUser("member@example.com", "$2a$10$hash", "집어21", null, true);

		mvc.perform(get(ME_PATH).header(HttpHeaders.AUTHORIZATION, bearer(userId))).andExpect(status().isOk())
				.andExpect(header().string(HttpHeaders.CACHE_CONTROL, "no-store"))
				.andExpect(jsonPath("$.userId").value(userId)).andExpect(jsonPath("$.nickname").value("집어21"))
				.andExpect(jsonPath("$.email").value("member@example.com"))
				.andExpect(jsonPath("$.authProvider").value("EMAIL")).andExpect(jsonPath("$.hasPassword").value(true))
				.andExpect(jsonPath("$.agreements.termsOfService").value(true))
				.andExpect(jsonPath("$.agreements.privacyPolicy").value(true))
				.andExpect(jsonPath("$.agreements.marketing").value(true))
				.andExpect(jsonPath("$.agreements.termsAgreedAt").value("2026-11-21T06:00:00Z"))
				.andExpect(jsonPath("$.agreements.privacyAgreedAt").value("2026-11-21T06:00:00Z"))
				.andExpect(jsonPath("$.agreements.marketingAgreedAt").value("2026-11-21T06:00:00Z"));
	}

	@Test
	void 이메일을제공하지않은카카오회원_내정보를조회하면_이메일은null이고카카오유형과비밀번호없음과마케팅시각null을반환한다() throws Exception {
		Long oauthId = jdbc.queryForObject(
				"INSERT INTO ziper.oauth_users (provider, provider_id) VALUES ('KAKAO', 'kakao-1') RETURNING id",
				Long.class);
		Long userId = insertUser(null, null, "Ziper12345", oauthId, false);

		mvc.perform(get(ME_PATH).header(HttpHeaders.AUTHORIZATION, bearer(userId))).andExpect(status().isOk())
				.andExpect(jsonPath("$.email").doesNotExist()).andExpect(jsonPath("$.authProvider").value("KAKAO"))
				.andExpect(jsonPath("$.hasPassword").value(false))
				.andExpect(jsonPath("$.agreements.marketing").value(false))
				.andExpect(jsonPath("$.agreements.marketingAgreedAt").doesNotExist());
	}

	@Test
	void 사용가능한새닉네임_닉네임을변경하면_저장하고내정보와중복확인에반영된다() throws Exception {
		Long userId = insertUser("member@example.com", "$2a$10$hash", "집어21", null, false);

		changeNickname(userId, "감자").andExpect(status().isOk()).andExpect(jsonPath("$.nickname").value("감자"));

		assertThat(jdbc.queryForObject("SELECT nickname FROM ziper.users WHERE id = ?", String.class, userId))
				.isEqualTo("감자");
		mvc.perform(get(ME_PATH).header(HttpHeaders.AUTHORIZATION, bearer(userId)))
				.andExpect(jsonPath("$.nickname").value("감자"));
		mvc.perform(get("/api/v1/users/nickname/availability").param("nickname", "감자")).andExpect(status().isConflict())
				.andExpect(jsonPath("$.code").value("DUPLICATE_NICKNAME"));
		mvc.perform(get("/api/v1/users/nickname/availability").param("nickname", "집어21")).andExpect(status().isOk());
	}

	@Test
	void 현재와같은닉네임_닉네임을변경하면_변경없이200을반환한다() throws Exception {
		Long userId = insertUser("member@example.com", "$2a$10$hash", "집어21", null, false);

		changeNickname(userId, "집어21").andExpect(status().isOk()).andExpect(jsonPath("$.nickname").value("집어21"));
	}

	@Test
	void 다른회원이쓰는닉네임_닉네임을변경하면_409이고기존닉네임을유지한다() throws Exception {
		Long userId = insertUser("member@example.com", "$2a$10$hash", "집어21", null, false);
		insertUser("other@example.com", "$2a$10$hash", "우사기", null, false);

		changeNickname(userId, "우사기").andExpect(status().isConflict())
				.andExpect(jsonPath("$.code").value("DUPLICATE_NICKNAME"));

		assertThat(jdbc.queryForObject("SELECT nickname FROM ziper.users WHERE id = ?", String.class, userId))
				.isEqualTo("집어21");
	}

	@ParameterizedTest
	@ValueSource(strings = {"가", "열한글자닉네임입니다요", "감 자", "감자!", "ㄱㄴ"})
	void 형식에맞지않는닉네임_닉네임을변경하면_400이다(String nickname) throws Exception {
		Long userId = insertUser("member@example.com", "$2a$10$hash", "집어21", null, false);

		changeNickname(userId, nickname).andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.code").value("INVALID_NICKNAME"));
	}

	@Test
	void 닉네임이빠진요청_닉네임을변경하면_400이다() throws Exception {
		Long userId = insertUser("member@example.com", "$2a$10$hash", "집어21", null, false);

		mvc.perform(patch(NICKNAME_PATH).header(HttpHeaders.AUTHORIZATION, bearer(userId))
				.contentType(MediaType.APPLICATION_JSON).content("{}")).andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.code").value("INVALID_NICKNAME"));
	}

	@Test
	void 탈퇴한회원토큰_내정보조회와닉네임변경을호출하면_401이다() throws Exception {
		Long userId = insertUser("member@example.com", "$2a$10$hash", "집어21", null, false);
		jdbc.update("UPDATE ziper.users SET status = 'WITHDRAWN' WHERE id = ?", userId);

		mvc.perform(get(ME_PATH).header(HttpHeaders.AUTHORIZATION, bearer(userId)))
				.andExpect(status().isUnauthorized());
		changeNickname(userId, "감자").andExpect(status().isUnauthorized());
	}

	@Test
	void 두회원이같은닉네임을노리는상황_동시에닉네임을변경하면_한명만성공하고나머지는409이다() throws Exception {
		Long first = insertUser("first@example.com", "$2a$10$hash", "첫번째", null, false);
		Long second = insertUser("second@example.com", "$2a$10$hash", "두번째", null, false);
		CountDownLatch start = new CountDownLatch(1);
		ExecutorService executor = Executors.newFixedThreadPool(2);
		try {
			List<Future<Integer>> results = new ArrayList<>();
			for (Long userId : List.of(first, second)) {
				Callable<Integer> call = () -> {
					start.await();
					return changeNickname(userId, "감자").andReturn().getResponse().getStatus();
				};
				results.add(executor.submit(call));
			}
			start.countDown();
			List<Integer> statuses = new ArrayList<>();
			for (Future<Integer> result : results) {
				statuses.add(result.get());
			}
			assertThat(statuses).containsExactlyInAnyOrder(200, 409);
		} finally {
			executor.shutdownNow();
		}
		assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM ziper.users WHERE nickname = '감자'", Integer.class))
				.isEqualTo(1);
	}

	private ResultActions changeNickname(Long userId, String nickname) throws Exception {
		return mvc.perform(patch(NICKNAME_PATH).header(HttpHeaders.AUTHORIZATION, bearer(userId))
				.contentType(MediaType.APPLICATION_JSON)
				.content(objectMapper.writeValueAsString(Map.of("nickname", nickname))));
	}

	private String bearer(Long userId) {
		return "Bearer " + jwtTokenProvider.issueAccessToken(userId);
	}

	private Long insertUser(String email, String passwordHash, String nickname, Long oauthConnectId,
			boolean marketingAgreed) {
		Timestamp agreedAt = Timestamp.from(AGREED_AT);
		return jdbc.queryForObject("""
				INSERT INTO ziper.users (email, password_hash, nickname, status, marketing_agreed, marketing_agreed_at,
				                         terms_agreed_at, privacy_agreed_at, oauth_connect)
				VALUES (?, ?, ?, 'ACTIVE', ?, (? AT TIME ZONE 'UTC'), ?, ?, ?)
				RETURNING id
				""", Long.class, email, passwordHash, nickname, marketingAgreed, agreedAt, agreedAt, agreedAt,
				oauthConnectId);
	}

	private void clearDatabase() {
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
