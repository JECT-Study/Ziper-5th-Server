package com.ject.ziper.global.security;

import java.nio.charset.StandardCharsets;
import java.util.regex.Pattern;

import com.ject.ziper.global.error.BusinessException;
import com.ject.ziper.global.error.ErrorCode;

/** 비밀번호 복잡도 규칙과 BCrypt 입력 길이 한도를 한 곳에서 검증한다. */
public final class PasswordPolicy {
	private static final int BCRYPT_MAX_BYTES = 72;
	// 영문·숫자·특수문자를 각각 1자 이상 포함한 공백 없는 ASCII 출력 문자 8~64자. BCrypt 72바이트 입력 한도 안에 둔다.
	private static final Pattern PASSWORD = Pattern
			.compile("(?=.*[A-Za-z])(?=.*[0-9])(?=.*[!-/:-@\\[-`{-~])[!-~]{8,64}");

	private PasswordPolicy() {
	}

	public static boolean isValid(String password) {
		return password != null && PASSWORD.matcher(password).matches();
	}

	public static void validate(String password) {
		if (!isValid(password)) {
			throw new BusinessException(ErrorCode.INVALID_PASSWORD);
		}
	}

	public static boolean isWithinBcryptLimit(String password) {
		return password != null && !password.isEmpty()
				&& password.getBytes(StandardCharsets.UTF_8).length <= BCRYPT_MAX_BYTES;
	}
}
