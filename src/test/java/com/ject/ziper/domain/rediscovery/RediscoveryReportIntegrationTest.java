package com.ject.ziper.domain.rediscovery;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.sql.Timestamp;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Map;
import java.util.stream.IntStream;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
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
class RediscoveryReportIntegrationTest extends PostgresTestSupport {
	private static final String REPORT_PATH = "/api/v1/rediscovery/report";

	@Autowired
	private MockMvc mvc;

	@Autowired
	private ObjectMapper objectMapper;

	@Autowired
	private JdbcTemplate jdbc;

	@Autowired
	private JwtTokenProvider jwtTokenProvider;

	private Long userId;
	private Long otherUserId;
	private String accessToken;
	private int urlSequence;

	@BeforeEach
	void setUp() {
		clearDatabase();
		userId = insertUser("report-owner@example.com", "리포트오너");
		otherUserId = insertUser("report-other@example.com", "다른유저");
		accessToken = jwtTokenProvider.issueAccessToken(userId);
		urlSequence = 0;
	}

	@AfterEach
	void tearDown() {
		clearDatabase();
	}

	@Test
	void 인증토큰이없는요청_리포트를집계하면_401을반환한다() throws Exception {
		mvc.perform(post(REPORT_PATH).contentType(MediaType.APPLICATION_JSON).content("{\"items\":[]}"))
				.andExpect(status().isUnauthorized());
	}

	@Test
	void 구매유지삭제가섞인세션_리포트를집계하면_액션별개수와삭제상품가격합계를반환한다() throws Exception {
		Long purchased = insertCard(userId, 50000L, "PURCHASED", false);
		Long keepA = insertCard(userId, 10000L, "PLANNED", false);
		Long keepB = insertCard(userId, 20000L, "PLANNED", false);
		Long deletedA = insertCard(userId, 39000L, "PLANNED", true);
		Long deletedB = insertCard(userId, 27500L, "PLANNED", true);

		report(List.of(item(purchased, "PURCHASE"), item(keepA, "KEEP"), item(deletedA, "DELETE"), item(keepB, "KEEP"),
				item(deletedB, "DELETE"))).andExpect(status().isOk())
				.andExpect(jsonPath("$.totalProcessedCount").value(5)).andExpect(jsonPath("$.keepCount").value(2))
				.andExpect(jsonPath("$.purchaseCount").value(1)).andExpect(jsonPath("$.deleteCount").value(2))
				.andExpect(jsonPath("$.deleteTotalPrice").value(66500));
	}

	@Test
	void 삭제가없는세션_리포트를집계하면_정리한위시금액은0원이다() throws Exception {
		Long keep = insertCard(userId, 10000L, "PLANNED", false);

		report(List.of(item(keep, "KEEP"))).andExpect(status().isOk())
				.andExpect(jsonPath("$.totalProcessedCount").value(1)).andExpect(jsonPath("$.deleteCount").value(0))
				.andExpect(jsonPath("$.deleteTotalPrice").value(0));
	}

	@Test
	void 처리한카드가없는세션_리포트를집계하면_모든값이0이다() throws Exception {
		report(List.of()).andExpect(status().isOk()).andExpect(jsonPath("$.totalProcessedCount").value(0))
				.andExpect(jsonPath("$.keepCount").value(0)).andExpect(jsonPath("$.purchaseCount").value(0))
				.andExpect(jsonPath("$.deleteCount").value(0)).andExpect(jsonPath("$.deleteTotalPrice").value(0));
	}

	@Test
	void 리포트를집계한상태_카드를다시조회하면_카드상태와재발견주기가바뀌지않는다() throws Exception {
		Long keep = insertCard(userId, 10000L, "PLANNED", false);
		Map<String, Object> before = cardState(keep);

		report(List.of(item(keep, "KEEP"))).andExpect(status().isOk());

		assertThat(cardState(keep)).isEqualTo(before);
		assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM ziper.user_card_events", Integer.class)).isZero();
	}

	@Test
	void 같은카드ID가중복된요청_리포트를집계하면_400을반환한다() throws Exception {
		Long card = insertCard(userId, 10000L, "PLANNED", false);

		report(List.of(item(card, "KEEP"), item(card, "DELETE"))).andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.code").value("INVALID_REQUEST"));
	}

	@Test
	void 허용하지않은액션이나빠진값이있는요청_리포트를집계하면_400을반환한다() throws Exception {
		Long card = insertCard(userId, 10000L, "PLANNED", false);

		postJson("{\"items\":[{\"cardId\":" + card + ",\"action\":\"SKIP\"}]}").andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.code").value("INVALID_REQUEST"));
		postJson("{\"items\":[{\"cardId\":" + card + "}]}").andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.code").value("INVALID_REQUEST"));
		postJson("{\"items\":[{\"cardId\":0,\"action\":\"KEEP\"}]}").andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.code").value("INVALID_REQUEST"));
		postJson("{}").andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("INVALID_REQUEST"));
	}

	@Test
	void 최대개수를넘는요청_리포트를집계하면_400을반환한다() throws Exception {
		List<Map<String, Object>> items = IntStream.rangeClosed(1, 1_001).mapToObj(i -> item((long) i, "KEEP"))
				.toList();

		report(items).andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("INVALID_REQUEST"));
	}

	@Test
	void 타인카드나없는카드가섞인요청_리포트를집계하면_404를반환한다() throws Exception {
		Long mine = insertCard(userId, 10000L, "PLANNED", false);
		Long others = insertCard(otherUserId, 20000L, "PLANNED", true);

		report(List.of(item(mine, "KEEP"), item(others, "DELETE"))).andExpect(status().isNotFound())
				.andExpect(jsonPath("$.code").value("PRODUCT_CARD_NOT_FOUND"));
		report(List.of(item(mine, "KEEP"), item(others + 1_000_000L, "DELETE"))).andExpect(status().isNotFound())
				.andExpect(jsonPath("$.code").value("PRODUCT_CARD_NOT_FOUND"));
	}

	private ResultActions report(List<Map<String, Object>> items) throws Exception {
		return postJson(objectMapper.writeValueAsString(Map.of("items", items)));
	}

	private ResultActions postJson(String body) throws Exception {
		return mvc.perform(post(REPORT_PATH).header(HttpHeaders.AUTHORIZATION, "Bearer " + accessToken)
				.contentType(MediaType.APPLICATION_JSON).content(body));
	}

	private static Map<String, Object> item(Long cardId, String action) {
		return Map.of("cardId", cardId, "action", action);
	}

	private Map<String, Object> cardState(Long cardId) {
		return jdbc.queryForMap("""
				SELECT status, is_deleted, rediscovery_stage, next_rediscovery_at, last_interacted_at, updated_at
				FROM ziper.product_cards WHERE id = ?
				""", cardId);
	}

	private Long insertCard(Long ownerId, Long price, String status, boolean deleted) {
		urlSequence++;
		Instant now = Instant.now().truncatedTo(ChronoUnit.SECONDS);
		Instant createdAt = now.minus(20, ChronoUnit.DAYS);
		return jdbc.queryForObject("""
				INSERT INTO ziper.product_cards (
				    user_id, product_url, product_title, price, fallback_icon, metadata_source, image_status,
				    status, link_status, last_interacted_at, next_rediscovery_at, is_deleted, deleted_at,
				    created_at, updated_at
				) VALUES (?, ?, '상품', ?, 'TOP', 'MANUAL', 'NONE', ?, 'AVAILABLE', ?, ?, ?, ?, ?, ?)
				RETURNING id
				""", Long.class, ownerId, "https://www.musinsa.com/products/" + (7000 + urlSequence), price, status,
				Timestamp.from(createdAt), Timestamp.from(now.minus(1, ChronoUnit.DAYS)), deleted,
				deleted ? Timestamp.from(now) : null, Timestamp.from(createdAt), Timestamp.from(createdAt));
	}

	private Long insertUser(String email, String nickname) {
		return jdbc.queryForObject(
				"INSERT INTO ziper.users (email, nickname, status) VALUES (?, ?, 'ACTIVE') RETURNING id", Long.class,
				email, nickname);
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
		jdbc.update("DELETE FROM ziper.sessions");
		jdbc.update("DELETE FROM ziper.oauth_users");
		jdbc.update("DELETE FROM ziper.users");
	}
}
