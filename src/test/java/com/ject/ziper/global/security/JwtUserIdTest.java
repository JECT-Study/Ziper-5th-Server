package com.ject.ziper.global.security;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Instant;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.springframework.security.oauth2.jwt.Jwt;

import com.ject.ziper.global.error.BusinessException;

class JwtUserIdTest {
	@Test
	void 유효한양수ID_파싱하면_Long값을반환한다() {
		assertThat(JwtUserId.parse("1")).isEqualTo(1L);
		assertThat(JwtUserId.parse(String.valueOf(Long.MAX_VALUE))).isEqualTo(Long.MAX_VALUE);
	}

	@Test
	void 잘못된ID형식_파싱하면_인증대상에서제외한다() {
		for (String subject : List.of("", "0", "-1", "+1", "1.0", "１２", "9223372036854775808")) {
			assertThat(JwtUserId.parse(subject)).isNull();
		}
		assertThat(JwtUserId.parse(null)).isNull();
	}

	@Test
	void JWT가없거나사용자ID가잘못된경우_요구하면_인증오류를반환한다() {
		assertThatThrownBy(() -> JwtUserId.require(null)).isInstanceOf(BusinessException.class);
		Jwt jwt = Jwt.withTokenValue("test").header("alg", "none").subject("0")
				.issuedAt(Instant.parse("2026-01-01T00:00:00Z")).expiresAt(Instant.parse("2027-01-01T00:00:00Z"))
				.build();
		assertThatThrownBy(() -> JwtUserId.require(jwt)).isInstanceOf(BusinessException.class);
	}
}
