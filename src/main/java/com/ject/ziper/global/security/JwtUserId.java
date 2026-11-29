package com.ject.ziper.global.security;

import org.springframework.security.oauth2.jwt.Jwt;

import com.ject.ziper.global.error.BusinessException;
import com.ject.ziper.global.error.ErrorCode;

/** JWT subject에 담긴 회원 ID의 형식과 범위를 한 곳에서 검증한다. */
public final class JwtUserId {
	private static final String MAX_LONG_TEXT = String.valueOf(Long.MAX_VALUE);

	private JwtUserId() {
	}

	public static Long parse(String subject) {
		if (subject == null || subject.isEmpty() || subject.length() > MAX_LONG_TEXT.length()
				|| !subject.chars().allMatch(character -> character >= '0' && character <= '9')
				|| (subject.length() == MAX_LONG_TEXT.length() && subject.compareTo(MAX_LONG_TEXT) > 0)) {
			return null;
		}
		long userId = Long.parseLong(subject);
		return userId > 0L ? userId : null;
	}

	public static Long require(Jwt jwt) {
		Long userId = jwt == null ? null : parse(jwt.getSubject());
		if (userId == null) {
			throw new BusinessException(ErrorCode.UNAUTHORIZED);
		}
		return userId;
	}
}
