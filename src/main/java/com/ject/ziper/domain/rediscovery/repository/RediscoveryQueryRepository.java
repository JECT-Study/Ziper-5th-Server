package com.ject.ziper.domain.rediscovery.repository;

import java.sql.Timestamp;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;

import com.ject.ziper.domain.product.entity.FallbackIcon;
import com.ject.ziper.domain.product.entity.ProductImageStatus;
import com.ject.ziper.domain.product.link.entity.ProductLinkCheckSource;
import com.ject.ziper.domain.product.link.entity.ProductLinkStatus;
import com.ject.ziper.domain.tag.dto.TagResponse;

@Repository
public class RediscoveryQueryRepository {
	/**
	 * 재발견 대상 카드의 상태 조건. 재발견 대상 판정 규칙은 이 저장소만 알며, 홈 재발견 대기 수는
	 * {@link #countCandidates}로 결과만 받는다. 카드 별칭은 {@code pc}이며 소유자와 주기 도래 조건은 각 쿼리가
	 * 결합한다. {@code idx_product_cards_rediscovery_queue}(V14)의 부분 조건과 같아야 한다.
	 * 품절({@code SOLD_OUT})은 1차 MVP에서 제외하지 않는다.
	 */
	private static final String CANDIDATE_STATE_CONDITION = """
			pc.is_deleted = FALSE
			  AND pc.status = 'PLANNED'
			  AND pc.link_status <> 'REMOVED'""";

	private final NamedParameterJdbcTemplate namedJdbc;

	public RediscoveryQueryRepository(JdbcTemplate jdbc) {
		this.namedJdbc = new NamedParameterJdbcTemplate(jdbc);
	}

	/** 홈 재발견 대기 수. {@link #findCandidates}와 같은 대상 조건으로 센다. */
	public long countCandidates(long userId, Instant now) {
		MapSqlParameterSource params = new MapSqlParameterSource().addValue("userId", userId).addValue("now",
				Timestamp.from(now));
		Long count = namedJdbc.queryForObject("""
				SELECT COUNT(*)
				FROM ziper.product_cards pc
				WHERE pc.user_id = :userId
				  AND pc.next_rediscovery_at <= :now
				  AND\s""" + CANDIDATE_STATE_CONDITION, params, Long.class);
		return count != null ? count : 0L;
	}

	/**
	 * 재발견 대상 카드를 보드 저장 빈도 순으로 조회한다. 활성 보드마다 {@code since} 이후 생성된 활성 연결 수와 최근 연결
	 * 시각으로 순위를 매기고, 카드는 활성 연결로 소속된 활성 보드 중 가장 높은 순위를 따른다. 보드에서 제거된 연결(V13
	 * {@code product_board_card.is_deleted})은 빈도와 {@code savedBoardCount}에 넣지 않는다.
	 * 동일 순위 안에서는 주기 도래가 오래된 카드부터 반환한다.
	 */
	public List<RediscoveryCardRow> findCandidates(long userId, Instant now, Instant since) {
		MapSqlParameterSource params = new MapSqlParameterSource().addValue("userId", userId)
				.addValue("now", Timestamp.from(now)).addValue("since", Timestamp.from(since));
		return namedJdbc.query("""
				WITH board_frequency AS (
				    SELECT pb.id AS board_id,
				           COUNT(pc.id) AS recent_count,
				           MAX(pbc.created_at) FILTER (WHERE pc.id IS NOT NULL) AS recent_at
				    FROM ziper.product_boards pb
				    LEFT JOIN ziper.product_board_card pbc
				           ON pbc.board_id = pb.id
				          AND pbc.is_deleted = FALSE
				          AND pbc.created_at >= :since
				    LEFT JOIN ziper.product_cards pc
				           ON pc.id = pbc.card_id
				          AND pc.user_id = pb.user_id
				          AND pc.is_deleted = FALSE
				    WHERE pb.user_id = :userId
				      AND pb.is_deleted = FALSE
				    GROUP BY pb.id
				),
				board_rank AS (
				    SELECT board_id,
				           ROW_NUMBER() OVER (
				               ORDER BY recent_count DESC, recent_at DESC NULLS LAST, board_id DESC
				           ) AS board_rank
				    FROM board_frequency
				),
				card_board AS (
				    SELECT pbc.card_id,
				           MIN(br.board_rank) AS best_board_rank,
				           COUNT(*) AS saved_board_count
				    FROM ziper.product_board_card pbc
				    JOIN board_rank br ON br.board_id = pbc.board_id
				    WHERE pbc.is_deleted = FALSE
				    GROUP BY pbc.card_id
				)
				SELECT pc.id,
				       pc.shop,
				       pc.product_title,
				       pc.price,
				       pc.memo,
				       pc.image_url,
				       pc.image_file_id,
				       pc.fallback_icon,
				       pc.image_status,
				       pc.link_status,
				       pc.link_checked_at,
				       pc.link_check_source,
				       pc.rediscovery_stage,
				       pc.last_interacted_at,
				       COALESCE(cb.saved_board_count, 0) AS saved_board_count
				FROM ziper.product_cards pc
				LEFT JOIN card_board cb ON cb.card_id = pc.id
				WHERE pc.user_id = :userId
				  AND pc.next_rediscovery_at <= :now
				  AND\s""" + CANDIDATE_STATE_CONDITION + """

				ORDER BY cb.best_board_rank ASC NULLS LAST, pc.next_rediscovery_at ASC, pc.id ASC
				""", params, (rs, rowNum) -> new RediscoveryCardRow(rs.getLong("id"), rs.getString("shop"),
				rs.getString("product_title"), rs.getLong("price"), rs.getString("memo"), rs.getString("image_url"),
				rs.getObject("image_file_id", Long.class),
				FallbackIcon.fromValue(rs.getString("fallback_icon")).orElse(null),
				ProductImageStatus.fromValue(rs.getString("image_status")).orElse(ProductImageStatus.NONE),
				ProductLinkStatus.fromValue(rs.getString("link_status")).orElse(ProductLinkStatus.UNKNOWN),
				toInstant(rs.getObject("link_checked_at", OffsetDateTime.class)),
				ProductLinkCheckSource.fromValue(rs.getString("link_check_source")).orElse(null),
				rs.getInt("rediscovery_stage"), toInstant(rs.getObject("last_interacted_at", OffsetDateTime.class)),
				rs.getInt("saved_board_count")));
	}

	public Map<Long, List<TagResponse>> findTagsByCardIds(List<Long> cardIds) {
		if (cardIds.isEmpty()) {
			return Map.of();
		}
		Map<Long, List<TagResponse>> tagsByCardId = new LinkedHashMap<>();
		namedJdbc.query("""
				SELECT pct.card_id,
				       t.id AS tag_id,
				       t.title,
				       t.is_default
				FROM ziper.product_card_tags pct
				JOIN ziper.tags t ON t.id = pct.tag_id
				WHERE pct.card_id IN (:cardIds)
				ORDER BY pct.card_id ASC, t.is_default DESC, t.id ASC
				""", new MapSqlParameterSource("cardIds", cardIds), rs -> {
			TagResponse tag = new TagResponse(rs.getLong("tag_id"), rs.getString("title"), rs.getBoolean("is_default"));
			tagsByCardId.computeIfAbsent(rs.getLong("card_id"), key -> new ArrayList<>()).add(tag);
		});
		return tagsByCardId;
	}

	private static Instant toInstant(OffsetDateTime value) {
		return value == null ? null : value.toInstant();
	}

	public record RediscoveryCardRow(Long cardId, String shop, String productTitle, Long price, String memo,
			String imageUrl, Long imageFileId, FallbackIcon fallbackIcon, ProductImageStatus imageStatus,
			ProductLinkStatus linkStatus, Instant linkCheckedAt, ProductLinkCheckSource linkCheckSource,
			int rediscoveryStage, Instant lastInteractedAt, int savedBoardCount) {
	}
}
