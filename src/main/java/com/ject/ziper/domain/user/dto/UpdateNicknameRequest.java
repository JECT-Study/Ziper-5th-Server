package com.ject.ziper.domain.user.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.media.Schema.RequiredMode;

@Schema(description = "닉네임 변경 요청")
public record UpdateNicknameRequest(
		@Schema(description = "새 닉네임 (한글·영문·숫자 2~10자, 공백·특수문자 불가)", example = "감자", requiredMode = RequiredMode.REQUIRED) String nickname) {
}
