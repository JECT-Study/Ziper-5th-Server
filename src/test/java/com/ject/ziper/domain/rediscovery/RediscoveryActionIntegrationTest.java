package com.ject.ziper.domain.rediscovery;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.sql.Timestamp;
import java.time.Instant;
import java.time.temporal.ChronoUnit;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

import com.ject.ziper.global.persistence.PostgresTestSupport;
import com.ject.ziper.global.security.JwtTokenProvider;

@SpringBootTest
@ActiveProfiles("test")
@AutoConfigureMockMvc
class RediscoveryActionIntegrationTest extends PostgresTestSupport {
	private static final String QUEUE_PATH = "/api/v1/rediscovery/cards";

	@Autowired
	private MockMvc mvc;

	@Autowired
	private JdbcTemplate jdbc;

	@Autowired
	private JwtTokenProvider jwtTokenProvider;

	private Long userId;
	private Long otherUserId;
	private Long boardA;
	private Long boardB;
	private Instant now;
	private int urlSequence;

	@BeforeEach
	void setUp() {
		clearDatabase();
		userId = insertUser("action-owner@example.com", "액션오너");
		otherUserId = insertUser("action-other@example.com", "다른유저");
		boardA = insertBoard(userId, "보드A");
		boardB = insertBoard(userId, "보드B");
		now = Instant.now().truncatedTo(ChronoUnit.SECONDS);
		urlSequence = 0;
	}

	@AfterEach
	void tearDown() {
		clearDatabase();
	}

	@Test
	void 인증토큰이없는요청_액션을보내면_401이다() throws Exception {
		mvc.perform(post(QUEUE_PATH + "/1/actions").contentType(MediaType.APPLICATION_JSON)
				.content("{\"action\":\"KEEP\"}")).andExpect(status().isUnauthorized());
	}

	@ParameterizedTest
	@CsvSource({"0, 1, 30", "1, 2, 90", "2, 2, 90"})
	void 재발견단계별카드_유지하면_다음단계와30일또는90일뒤로미루고큐에서빠진다(int stage, int nextStage, int days) throws Exception {
		Long cardId = dueCard(userId, stage);
		link(boardA, cardId);
		link(boardB, cardId);

		action(cardId, "KEEP").andExpect(status().isOk()).andExpect(jsonPath("$.cardId").value(cardId))
				.andExpect(jsonPath("$.action").value("KEEP")).andExpect(jsonPath("$.affectedBoardCount").value(2))
				.andExpect(jsonPath("$.nextRediscoveryDays").value(days));

		assertThat(jdbc.queryForObject("SELECT rediscovery_stage FROM ziper.product_cards WHERE id = ?", Integer.class,
				cardId)).isEqualTo(nextStage);
		Instant next = jdbc.queryForObject("SELECT next_rediscovery_at FROM ziper.product_cards WHERE id = ?",
				Timestamp.class, cardId).toInstant();
		assertThat(next).isBetween(now.plus(days, ChronoUnit.DAYS).minusSeconds(60),
				now.plus(days, ChronoUnit.DAYS).plusSeconds(60));
		assertThat(eventTypes(cardId)).isEqualTo("REDISCOVERY_KEEP");
		assertThat(activeLinks(cardId)).isEqualTo(2);
		queue().andExpect(jsonPath("$.totalCount").value(0));
	}

	@Test
	void 두보드에담긴카드_구매했어요하면_구매완료목록으로옮기고보드연결을해제한다() throws Exception {
		Long cardId = dueCard(userId, 0);
		link(boardA, cardId);
		link(boardB, cardId);

		action(cardId, "PURCHASE").andExpect(status().isOk()).andExpect(jsonPath("$.action").value("PURCHASE"))
				.andExpect(jsonPath("$.affectedBoardCount").value(2))
				.andExpect(jsonPath("$.nextRediscoveryDays").doesNotExist());

		assertThat(jdbc.queryForObject("SELECT status FROM ziper.product_cards WHERE id = ?", String.class, cardId))
				.isEqualTo("PURCHASED");
		assertThat(activeLinks(cardId)).isZero();
		assertThat(eventTypes(cardId)).isEqualTo("REDISCOVERY_PURCHASE");
		queue().andExpect(jsonPath("$.totalCount").value(0));
		mvc.perform(get("/api/v1/products/purchased").header(HttpHeaders.AUTHORIZATION, bearer(userId)))
				.andExpect(status().isOk()).andExpect(jsonPath("$.items[0].cardId").value(cardId));
	}

	@Test
	void 두보드에담긴카드_삭제하면_모든보드에서빼고휴지통으로옮긴다() throws Exception {
		Long cardId = dueCard(userId, 0);
		link(boardA, cardId);
		link(boardB, cardId);

		action(cardId, "DELETE").andExpect(status().isOk()).andExpect(jsonPath("$.action").value("DELETE"))
				.andExpect(jsonPath("$.affectedBoardCount").value(2))
				.andExpect(jsonPath("$.nextRediscoveryDays").doesNotExist());

		assertThat(
				jdbc.queryForObject("SELECT is_deleted FROM ziper.product_cards WHERE id = ?", Boolean.class, cardId))
				.isTrue();
		assertThat(activeLinks(cardId)).isZero();
		assertThat(eventTypes(cardId)).isEqualTo("REDISCOVERY_DELETE");
		queue().andExpect(jsonPath("$.totalCount").value(0));
		mvc.perform(get("/api/v1/trash/products").header(HttpHeaders.AUTHORIZATION, bearer(userId)))
				.andExpect(status().isOk()).andExpect(jsonPath("$.items[0].cardId").value(cardId));
	}

	@Test
	void 타인카드나없는카드나휴지통카드_액션을보내면_404이고변경하지않는다() throws Exception {
		Long othersCard = dueCard(otherUserId, 0);
		Long trashed = dueCard(userId, 0);
		jdbc.update("UPDATE ziper.product_cards SET is_deleted = TRUE, deleted_at = now() WHERE id = ?", trashed);

		action(othersCard, "DELETE").andExpect(status().isNotFound())
				.andExpect(jsonPath("$.code").value("PRODUCT_CARD_NOT_FOUND"));
		action(othersCard + 1_000_000L, "KEEP").andExpect(status().isNotFound());
		action(trashed, "KEEP").andExpect(status().isNotFound());

		assertThat(jdbc.queryForObject("SELECT is_deleted FROM ziper.product_cards WHERE id = ?", Boolean.class,
				othersCard)).isFalse();
		assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM ziper.user_card_events", Integer.class)).isZero();
	}

	@Test
	void 이미구매완료된카드_액션을보내면_409이고변경하지않는다() throws Exception {
		Long cardId = dueCard(userId, 0);
		jdbc.update("UPDATE ziper.product_cards SET status = 'PURCHASED' WHERE id = ?", cardId);

		action(cardId, "DELETE").andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("CONFLICT"));

		assertThat(
				jdbc.queryForObject("SELECT is_deleted FROM ziper.product_cards WHERE id = ?", Boolean.class, cardId))
				.isFalse();
		assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM ziper.user_card_events", Integer.class)).isZero();
	}

	@Test
	void 허용하지않은액션이나액션누락_액션을보내면_400이다() throws Exception {
		Long cardId = dueCard(userId, 0);

		postJson(cardId, "{\"action\":\"SKIP\"}").andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.code").value("INVALID_REQUEST"));
		postJson(cardId, "{}").andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.code").value("INVALID_REQUEST"));
	}

	private ResultActions action(Long cardId, String action) throws Exception {
		return postJson(cardId, "{\"action\":\"" + action + "\"}");
	}

	private ResultActions postJson(Long cardId, String body) throws Exception {
		return mvc
				.perform(post(QUEUE_PATH + "/" + cardId + "/actions").header(HttpHeaders.AUTHORIZATION, bearer(userId))
						.contentType(MediaType.APPLICATION_JSON).content(body));
	}

	private ResultActions queue() throws Exception {
		return mvc.perform(get(QUEUE_PATH).header(HttpHeaders.AUTHORIZATION, bearer(userId)))
				.andExpect(status().isOk());
	}

	private String bearer(Long id) {
		return "Bearer " + jwtTokenProvider.issueAccessToken(id);
	}

	private String eventTypes(Long cardId) {
		return String.join(",", jdbc.queryForList(
				"SELECT event_type FROM ziper.user_card_events WHERE card_id = ? ORDER BY id", String.class, cardId));
	}

	private Integer activeLinks(Long cardId) {
		return jdbc.queryForObject(
				"SELECT COUNT(*) FROM ziper.product_board_card WHERE card_id = ? AND is_deleted = FALSE", Integer.class,
				cardId);
	}

	private Long dueCard(Long ownerId, int stage) {
		urlSequence++;
		Instant createdAt = now.minus(100, ChronoUnit.DAYS);
		return jdbc.queryForObject("""
				INSERT INTO ziper.product_cards (
				    user_id, product_url, product_title, price, fallback_icon, metadata_source, image_status,
				    status, link_status, rediscovery_stage, last_interacted_at, next_rediscovery_at,
				    created_at, updated_at
				) VALUES (?, ?, '상품', 10000, 'TOP', 'MANUAL', 'NONE', 'PLANNED', 'AVAILABLE', ?, ?, ?, ?, ?)
				RETURNING id
				""", Long.class, ownerId, "https://www.musinsa.com/products/" + (8000 + urlSequence), stage,
				Timestamp.from(createdAt), Timestamp.from(now.minus(1, ChronoUnit.DAYS)), Timestamp.from(createdAt),
				Timestamp.from(createdAt));
	}

	private void link(Long boardId, Long cardId) {
		jdbc.update("INSERT INTO ziper.product_board_card (board_id, card_id) VALUES (?, ?)", boardId, cardId);
	}

	private Long insertBoard(Long ownerId, String name) {
		return jdbc.queryForObject(
				"INSERT INTO ziper.product_boards (user_id, name, modifiable) VALUES (?, ?, TRUE) RETURNING id",
				Long.class, ownerId, name);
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
		jdbc.update("DELETE FROM ziper.tags WHERE user_id IS NOT NULL");
		jdbc.update("DELETE FROM ziper.sessions");
		jdbc.update("DELETE FROM ziper.oauth_users");
		jdbc.update("DELETE FROM ziper.users");
	}
}
