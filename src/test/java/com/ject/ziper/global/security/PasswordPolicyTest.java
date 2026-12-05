package com.ject.ziper.global.security;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import com.ject.ziper.global.error.BusinessException;
import com.ject.ziper.global.error.ErrorCode;

class PasswordPolicyTest {
	@ParameterizedTest
	@ValueSource(strings = {"abcd1234!", "Ziper2026@", "a1!aaaaa",
			"a1!aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa"})
	void 규칙을충족하는비밀번호가주어졌을때_검증하면_통과한다(String password) {
		assertThat(PasswordPolicy.isValid(password)).isTrue();
		assertThatCode(() -> PasswordPolicy.validate(password)).doesNotThrowAnyException();
	}

	@ParameterizedTest
	@ValueSource(strings = {"", "abcd123", "abcdefgh!", "12345678!", "abcd1234", "abcd 1234!", "비밀번호abc1!",
			"a1!aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa"})
	void 규칙을위반하는비밀번호가주어졌을때_검증하면_비밀번호오류를던진다(String password) {
		assertThat(PasswordPolicy.isValid(password)).isFalse();
		assertThatThrownBy(() -> PasswordPolicy.validate(password)).isInstanceOf(BusinessException.class)
				.extracting(exception -> ((BusinessException) exception).errorCode())
				.isEqualTo(ErrorCode.INVALID_PASSWORD);
	}

	@Test
	void 빈값이나칠십이바이트초과비밀번호가주어졌을때_BCrypt한도를검사하면_거부한다() {
		assertThat(PasswordPolicy.isWithinBcryptLimit(null)).isFalse();
		assertThat(PasswordPolicy.isWithinBcryptLimit("")).isFalse();
		assertThat(PasswordPolicy.isWithinBcryptLimit("a".repeat(72))).isTrue();
		assertThat(PasswordPolicy.isWithinBcryptLimit("a".repeat(73))).isFalse();
		assertThat(PasswordPolicy.isWithinBcryptLimit("가".repeat(25))).isFalse();
	}
}
