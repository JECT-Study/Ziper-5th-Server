package com.ject.ziper.global.observability;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

class QueryTemplateTest {
	@Test
	void 별칭과조건이있는SQL_표시할때_식별자와바인딩자리를유지하고직접작성한값을가린다() {
		String sql = "select u1_0.id from ziper.users u1_0 where u1_0.email=? and nickname='O''Brien' "
				+ "and active=true and score>1.5e-2 order by u1_0.id limit 20";
		assertThat(QueryTemplate.description(sql)).isEqualTo("select u1_0.id from ziper.users u1_0 where u1_0.email=? "
				+ "and nickname=? and active=? and score>? order by u1_0.id limit ?");
	}

	@Test
	void 안전하게처리할수없는SQL_표시할때_문장대신식별자만남긴다() {
		for (String sql : new String[]{"SELECT $$private$$", "SELECT 1 -- private", "SELECT /* private */ 1",
				"SELECT 'private", "SELECT 1; SELECT 2", "SET password = 'private'", "SELECT " + "?".repeat(4096)}) {
			assertThat(QueryTemplate.description(sql)).matches("JDBC [a-f0-9]{16}");
		}
		assertThat(QueryTemplate.description(null)).isEqualTo("JDBC unknown");
	}
}
