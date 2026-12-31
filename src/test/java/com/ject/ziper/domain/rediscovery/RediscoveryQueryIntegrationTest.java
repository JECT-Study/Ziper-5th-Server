package com.ject.ziper.domain.rediscovery;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.nio.charset.StandardCharsets;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.HttpHeaders;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.ject.ziper.global.persistence.PostgresTestSupport;
import com.ject.ziper.global.security.JwtTokenProvider;

@SpringBootTest
@ActiveProfiles("test")
@AutoConfigureMockMvc
class RediscoveryQueryIntegrationTest extends PostgresTestSupport {
	private static final String QUEUE_PATH = "/api/v1/rediscovery/cards";
	private static final String HOME_PATH = "/api/v1/home";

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
	private Instant now;
	private int urlSequence;

	@BeforeEach
	void setUp() {
		clearDatabase();
		userId = insertUser("rediscovery-owner@example.com", "재발견오너");
		otherUserId = insertUser("rediscovery-other@example.com", "다른유저");
		accessToken = jwtTokenProvider.issueAccessToken(userId);
		now = Instant.now().truncatedTo(ChronoUnit.SECONDS);
		urlSequence = 0;
	}

	@AfterEach
	void tearDown() {
		clearDatabase();
	}

	@Test
	void 인증토큰이없는요청_재발견큐를조회하면_401을반환한다() throws Exception {
		mvc.perform(get(QUEUE_PATH)).andExpect(status().isUnauthorized());
	}

	@Test
	void 재발견대상이없는사용자_재발견큐를조회하면_0건과빈목록을반환한다() throws Exception {
		mvc.perform(get(QUEUE_PATH).header(HttpHeaders.AUTHORIZATION, bearer())).andExpect(status().isOk())
				.andExpect(jsonPath("$.totalCount").value(0)).andExpect(jsonPath("$.cards.length()").value(0));
	}

	@Test
	void 대상과제외조건상품이혼재된상태_재발견큐를조회하면_품절을포함한대상만반환하고홈대기수와일치한다() throws Exception {
		Long boardId = insertBoard(userId, "기본 보드", now.minus(100, ChronoUnit.DAYS));
		Instant due = now.minus(1, ChronoUnit.DAYS);
		Instant future = now.plus(1, ChronoUnit.DAYS);
		Long available = card(userId, boardId, "AVAILABLE", "PLANNED", false, due);
		Long unknown = card(userId, boardId, "UNKNOWN", "PLANNED", false, due);
		Long soldOut = card(userId, boardId, "SOLD_OUT", "PLANNED", false, due);
		card(userId, boardId, "REMOVED", "PLANNED", false, due);
		card(userId, boardId, "AVAILABLE", "PURCHASED", false, due);
		card(userId, boardId, "AVAILABLE", "PLANNED", true, due);
		card(userId, boardId, "AVAILABLE", "PLANNED", false, future);
		Long otherBoardId = insertBoard(otherUserId, "기본 보드", now.minus(100, ChronoUnit.DAYS));
		card(otherUserId, otherBoardId, "AVAILABLE", "PLANNED", false, due);

		JsonNode queue = getQueue();

		assertThat(queue.path("totalCount").asInt()).isEqualTo(3);
		assertThat(cardIds(queue)).containsExactlyInAnyOrder(available, unknown, soldOut);
		JsonNode home = getJson(HOME_PATH);
		assertThat(home.path("rediscoveryCount").asLong()).isEqualTo(queue.path("totalCount").asLong());
	}

	@Test
	void 보드별최근30일저장빈도가다른상태_재발견큐를조회하면_빈도가높은보드의상품부터반환한다() throws Exception {
		Long boardA = insertBoard(userId, "A 빈도3", now.minus(100, ChronoUnit.DAYS));
		Long boardB = insertBoard(userId, "B 오래된", now.minus(100, ChronoUnit.DAYS));
		Long boardC = insertBoard(userId, "C 최근", now.minus(100, ChronoUnit.DAYS));
		Long boardD = insertBoard(userId, "D 덜최근", now.minus(100, ChronoUnit.DAYS));

		// A: 최근 30일 연결 3건
		Long cardA1 = dueCard(now.minus(2, ChronoUnit.DAYS));
		link(boardA, cardA1, now.minus(3, ChronoUnit.DAYS));
		Long cardA2 = dueCard(now.minus(10, ChronoUnit.DAYS));
		link(boardA, cardA2, now.minus(4, ChronoUnit.DAYS));
		Long cardAB = dueCard(now.minus(1, ChronoUnit.DAYS));
		link(boardA, cardAB, now.minus(5, ChronoUnit.DAYS));
		// B: 30일 이전 연결만 4건이라 빈도 0. 재발견 주기는 가장 오래됐지만 마지막 순서여야 한다.
		Long cardB = dueCard(now.minus(60, ChronoUnit.DAYS));
		link(boardB, cardB, now.minus(40, ChronoUnit.DAYS));
		link(boardB, cardAB, now.minus(40, ChronoUnit.DAYS));
		for (int i = 0; i < 2; i++) {
			link(boardB, futureCard(), now.minus(45, ChronoUnit.DAYS));
		}
		// C: 최근 연결 1건(2일 전), D: 최근 연결 1건(5일 전) + 휴지통 상품 연결 3건(빈도 미집계)
		Long cardC = dueCard(now.minus(1, ChronoUnit.DAYS));
		link(boardC, cardC, now.minus(2, ChronoUnit.DAYS));
		Long cardD = dueCard(now.minus(30, ChronoUnit.DAYS));
		link(boardD, cardD, now.minus(5, ChronoUnit.DAYS));
		for (int i = 0; i < 3; i++) {
			Long trashed = card(userId, null, "AVAILABLE", "PLANNED", true, now.minus(1, ChronoUnit.DAYS));
			link(boardD, trashed, now.minus(1, ChronoUnit.DAYS));
		}

		JsonNode queue = getQueue();

		assertThat(cardIds(queue)).containsExactly(cardA2, cardA1, cardAB, cardC, cardD, cardB);
		assertThat(cardById(queue, cardAB).path("savedBoardCount").asInt()).isEqualTo(2);
		assertThat(cardById(queue, cardB).path("savedBoardCount").asInt()).isEqualTo(1);
	}

	@Test
	void 삭제된보드의연결이많은상태_재발견큐를조회하면_삭제보드빈도를집계하지않는다() throws Exception {
		Long activeBoard = insertBoard(userId, "활성", now.minus(100, ChronoUnit.DAYS));
		Long deletedBoard = insertDeletedBoard(userId, "삭제됨", now.minus(100, ChronoUnit.DAYS));
		Long otherActiveBoard = insertBoard(userId, "활성2", now.minus(100, ChronoUnit.DAYS));
		// 활성 보드: 최근 연결 2건, 활성2: 최근 연결 1건, 삭제 보드: 최근 연결 4건(미집계)
		Long cardActive = dueCard(now.minus(1, ChronoUnit.DAYS));
		link(activeBoard, cardActive, now.minus(3, ChronoUnit.DAYS));
		link(activeBoard, futureCard(), now.minus(3, ChronoUnit.DAYS));
		Long cardShared = dueCard(now.minus(20, ChronoUnit.DAYS));
		link(deletedBoard, cardShared, now.minus(1, ChronoUnit.DAYS));
		link(otherActiveBoard, cardShared, now.minus(2, ChronoUnit.DAYS));
		for (int i = 0; i < 3; i++) {
			link(deletedBoard, futureCard(), now.minus(1, ChronoUnit.DAYS));
		}

		JsonNode queue = getQueue();

		// 삭제 보드를 집계하면 cardShared가 먼저 나온다. 활성 보드만 집계하므로 빈도 2인 보드의 cardActive가 먼저다.
		assertThat(cardIds(queue)).containsExactly(cardActive, cardShared);
		assertThat(cardById(queue, cardShared).path("savedBoardCount").asInt()).isEqualTo(1);
	}

	@Test
	void 보드에서제거한최근연결이많은상태_재발견큐를조회하면_제거된연결은빈도와저장보드수에넣지않는다() throws Exception {
		Long removedBoard = insertBoard(userId, "제거 많음", now.minus(100, ChronoUnit.DAYS));
		Long liveBoard = insertBoard(userId, "활성 연결2", now.minus(100, ChronoUnit.DAYS));
		Long warmBoard = insertBoard(userId, "활성 연결1", now.minus(100, ChronoUnit.DAYS));
		Long archiveBoard = insertBoard(userId, "보관", now.minus(100, ChronoUnit.DAYS));
		// liveBoard: 최근 활성 연결 2건, warmBoard: 최근 활성 연결 1건
		Long cardLive = dueCard(now.minus(1, ChronoUnit.DAYS));
		link(liveBoard, cardLive, now.minus(3, ChronoUnit.DAYS));
		link(liveBoard, futureCard(), now.minus(3, ChronoUnit.DAYS));
		Long cardShared = dueCard(now.minus(20, ChronoUnit.DAYS));
		link(warmBoard, cardShared, now.minus(5, ChronoUnit.DAYS));
		// removedBoard: 최근 연결 4건을 만든 뒤 보드 상품 제거 API로 모두 제거한다.
		// 다른 보드에 남은 상품이라 휴지통으로 가지 않고 재발견 대상이나 활성 카드로 남는다.
		link(removedBoard, cardShared, now.minus(1, ChronoUnit.DAYS));
		List<Long> removedCards = new ArrayList<>(List.of(cardShared));
		for (int i = 0; i < 3; i++) {
			Long kept = futureCard();
			link(archiveBoard, kept, now.minus(60, ChronoUnit.DAYS));
			link(removedBoard, kept, now.minus(1, ChronoUnit.DAYS));
			removedCards.add(kept);
		}
		for (Long cardId : removedCards) {
			mvc.perform(delete("/api/v1/boards/" + removedBoard + "/products/" + cardId)
					.header(HttpHeaders.AUTHORIZATION, bearer())).andExpect(status().isNoContent());
		}
		assertThat(jdbc.queryForObject(
				"SELECT COUNT(*) FROM ziper.product_board_card WHERE board_id = ? AND is_deleted = TRUE", Integer.class,
				removedBoard)).isEqualTo(4);

		JsonNode queue = getQueue();

		// 제거된 연결을 집계하면 removedBoard(빈도 4)의 cardShared가 먼저 나오고 저장 보드 수도 2가 된다.
		assertThat(cardIds(queue)).containsExactly(cardLive, cardShared);
		assertThat(cardById(queue, cardShared).path("savedBoardCount").asInt()).isEqualTo(1);
		assertThat(cardById(queue, cardLive).path("savedBoardCount").asInt()).isEqualTo(1);
	}

	@Test
	void 재발견대상카드_재발견큐를조회하면_메모태그링크상태경과일과단계를반환한다() throws Exception {
		Long boardId = insertBoard(userId, "기본 보드", now.minus(100, ChronoUnit.DAYS));
		Instant savedAt = now.minus(15, ChronoUnit.DAYS).minus(1, ChronoUnit.HOURS);
		Long cardId = jdbc.queryForObject("""
				INSERT INTO ziper.product_cards (
				    user_id, product_url, shop, product_title, price, memo, image_url, fallback_icon,
				    metadata_source, image_status, status, link_status, link_checked_at, link_check_source,
				    rediscovery_stage, last_interacted_at, next_rediscovery_at, created_at, updated_at
				) VALUES (?, 'https://www.musinsa.com/products/9001', '무신사', '니트', 39000, '세일할 때',
				          'https://image.msscdn.net/9001.jpg', 'TOP', 'CLIENT', 'NONE', 'PLANNED', 'SOLD_OUT', ?,
				          'CLIENT', 1, ?, ?, ?, ?)
				RETURNING id
				""", Long.class, userId, Timestamp.from(now.minus(1, ChronoUnit.DAYS)), Timestamp.from(savedAt),
				Timestamp.from(now.minus(1, ChronoUnit.MINUTES)), Timestamp.from(savedAt), Timestamp.from(savedAt));
		link(boardId, cardId, savedAt);
		Long winterTagId = jdbc.queryForObject("SELECT id FROM ziper.tags WHERE title = '겨울' AND user_id IS NULL",
				Long.class);
		jdbc.update("INSERT INTO ziper.product_card_tags (card_id, tag_id) VALUES (?, ?)", cardId, winterTagId);

		mvc.perform(get(QUEUE_PATH).header(HttpHeaders.AUTHORIZATION, bearer())).andExpect(status().isOk())
				.andExpect(jsonPath("$.totalCount").value(1)).andExpect(jsonPath("$.cards[0].cardId").value(cardId))
				.andExpect(jsonPath("$.cards[0].shop").value("무신사"))
				.andExpect(jsonPath("$.cards[0].productTitle").value("니트"))
				.andExpect(jsonPath("$.cards[0].price").value(39000))
				.andExpect(jsonPath("$.cards[0].memo").value("세일할 때"))
				.andExpect(jsonPath("$.cards[0].imageUrl").value("https://image.msscdn.net/9001.jpg"))
				.andExpect(jsonPath("$.cards[0].imageFileUrl").doesNotExist())
				.andExpect(jsonPath("$.cards[0].fallbackIcon").value("TOP"))
				.andExpect(jsonPath("$.cards[0].imageStatus").value("NONE"))
				.andExpect(jsonPath("$.cards[0].link.status").value("SOLD_OUT"))
				.andExpect(jsonPath("$.cards[0].link.source").value("CLIENT"))
				.andExpect(jsonPath("$.cards[0].tags[0].title").value("겨울"))
				.andExpect(jsonPath("$.cards[0].tags[0].isDefault").value(true))
				.andExpect(jsonPath("$.cards[0].savedBoardCount").value(1))
				.andExpect(jsonPath("$.cards[0].daysElapsed").value(15))
				.andExpect(jsonPath("$.cards[0].rediscoveryStage").value(1));
	}

	@Test
	void 재발견대상카드의상세를조회한상태_재발견큐를다시조회하면_7일리셋으로제외되고홈대기수도줄어든다() throws Exception {
		Long boardId = insertBoard(userId, "기본 보드", now.minus(100, ChronoUnit.DAYS));
		Long viewed = card(userId, boardId, "AVAILABLE", "PLANNED", false, now.minus(1, ChronoUnit.DAYS));
		Long untouched = card(userId, boardId, "AVAILABLE", "PLANNED", false, now.minus(1, ChronoUnit.DAYS));
		assertThat(getQueue().path("totalCount").asInt()).isEqualTo(2);

		mvc.perform(get("/api/v1/products/" + viewed).header(HttpHeaders.AUTHORIZATION, bearer()))
				.andExpect(status().isOk());

		JsonNode queue = getQueue();
		assertThat(cardIds(queue)).containsExactly(untouched);
		assertThat(getJson(HOME_PATH).path("rediscoveryCount").asLong()).isEqualTo(1L);
		Instant nextRediscoveryAt = jdbc
				.queryForObject("SELECT next_rediscovery_at FROM ziper.product_cards WHERE id = ?", Timestamp.class,
						viewed)
				.toInstant();
		assertThat(nextRediscoveryAt).isAfter(now.plus(6, ChronoUnit.DAYS)).isBefore(now.plus(8, ChronoUnit.DAYS));
	}

	@Test
	void 최신마이그레이션이적용된DB_재발견큐부분인덱스를조회하면_REMOVED만제외하고품절은포함한다() {
		String indexDef = jdbc.queryForObject("SELECT indexdef FROM pg_indexes WHERE schemaname = 'ziper' "
				+ "AND indexname = 'idx_product_cards_rediscovery_queue'", String.class);

		assertThat(indexDef).contains("link_status").contains("<> 'REMOVED'").doesNotContain("SOLD_OUT");
	}

	private JsonNode getQueue() throws Exception {
		return getJson(QUEUE_PATH);
	}

	private JsonNode getJson(String path) throws Exception {
		String body = mvc.perform(get(path).header(HttpHeaders.AUTHORIZATION, bearer())).andExpect(status().isOk())
				.andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
		return objectMapper.readTree(body);
	}

	private static List<Long> cardIds(JsonNode queue) {
		List<Long> ids = new ArrayList<>();
		queue.path("cards").forEach(card -> ids.add(card.path("cardId").asLong()));
		return ids;
	}

	private static JsonNode cardById(JsonNode queue, Long cardId) {
		for (JsonNode card : queue.path("cards")) {
			if (card.path("cardId").asLong() == cardId) {
				return card;
			}
		}
		throw new AssertionError("card not found: " + cardId);
	}

	private String bearer() {
		return "Bearer " + accessToken;
	}

	private Long dueCard(Instant nextRediscoveryAt) {
		return card(userId, null, "AVAILABLE", "PLANNED", false, nextRediscoveryAt);
	}

	private Long futureCard() {
		return card(userId, null, "AVAILABLE", "PLANNED", false, now.plus(10, ChronoUnit.DAYS));
	}

	private Long card(Long ownerId, Long boardId, String linkStatus, String status, boolean deleted,
			Instant nextRediscoveryAt) {
		urlSequence++;
		Instant createdAt = now.minus(100, ChronoUnit.DAYS);
		Long cardId = jdbc.queryForObject("""
				INSERT INTO ziper.product_cards (
				    user_id, product_url, product_title, price, fallback_icon, metadata_source, image_status,
				    status, link_status, last_interacted_at, next_rediscovery_at, is_deleted, deleted_at,
				    created_at, updated_at
				) VALUES (?, ?, '상품', 10000, 'TOP', 'MANUAL', 'NONE', ?, ?, ?, ?, ?, ?, ?, ?)
				RETURNING id
				""", Long.class, ownerId, "https://www.musinsa.com/products/" + (5000 + urlSequence), status,
				linkStatus, Timestamp.from(createdAt), Timestamp.from(nextRediscoveryAt), deleted,
				deleted ? Timestamp.from(now) : null, Timestamp.from(createdAt), Timestamp.from(createdAt));
		if (boardId != null) {
			link(boardId, cardId, createdAt);
		}
		return cardId;
	}

	private void link(Long boardId, Long cardId, Instant createdAt) {
		jdbc.update("INSERT INTO ziper.product_board_card (board_id, card_id, created_at) VALUES (?, ?, ?)", boardId,
				cardId, Timestamp.from(createdAt));
	}

	private Long insertBoard(Long ownerId, String name, Instant createdAt) {
		return jdbc.queryForObject(
				"INSERT INTO ziper.product_boards (user_id, name, modifiable, is_deleted, created_at) "
						+ "VALUES (?, ?, TRUE, FALSE, ?) RETURNING id",
				Long.class, ownerId, name, Timestamp.from(createdAt));
	}

	private Long insertDeletedBoard(Long ownerId, String name, Instant createdAt) {
		return jdbc.queryForObject(
				"INSERT INTO ziper.product_boards (user_id, name, modifiable, is_deleted, deleted_at, created_at) "
						+ "VALUES (?, ?, TRUE, TRUE, ?, ?) RETURNING id",
				Long.class, ownerId, name, Timestamp.from(now), Timestamp.from(createdAt));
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
