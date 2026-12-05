package com.ject.ziper.domain.rediscovery.repository;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
public class RediscoveryReportRepository {
	private final NamedParameterJdbcTemplate namedJdbc;

	public RediscoveryReportRepository(JdbcTemplate jdbc) {
		this.namedJdbc = new NamedParameterJdbcTemplate(jdbc);
	}

	/**
	 * 본인 소유 카드의 현재 저장 가격을 카드 ID별로 반환한다. 방금 휴지통으로 이동했거나 구매 완료된 카드도 포함하며, 타인 카드와 없는
	 * 카드는 결과에서 빠진다.
	 */
	public Map<Long, Long> findOwnedCardPrices(long userId, List<Long> cardIds) {
		MapSqlParameterSource params = new MapSqlParameterSource().addValue("userId", userId).addValue("cardIds",
				cardIds);
		Map<Long, Long> prices = new HashMap<>();
		namedJdbc.query("""
				SELECT pc.id, pc.price
				FROM ziper.product_cards pc
				WHERE pc.user_id = :userId
				  AND pc.id IN (:cardIds)
				""", params, rs -> {
			prices.put(rs.getLong("id"), rs.getLong("price"));
		});
		return prices;
	}
}
