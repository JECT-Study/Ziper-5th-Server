package com.ject.ziper.domain.user.dto;

import jakarta.validation.constraints.NotNull;

import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.media.Schema.RequiredMode;

@Schema(description = "비밀번호 변경 요청")
public record ChangePasswordRequest(
		@Schema(description = "현재 비밀번호", example = "abcd1234!", requiredMode = RequiredMode.REQUIRED) @NotNull String currentPassword,
		@Schema(description = "새 비밀번호 (영문·숫자·특수문자를 각각 1자 이상 포함한 공백 없는 8~64자)", example = "efgh5678@", requiredMode = RequiredMode.REQUIRED) @NotNull String newPassword) {
	@Override
	public String toString() {
		return "ChangePasswordRequest[currentPassword=****, newPassword=****]";
	}
}
