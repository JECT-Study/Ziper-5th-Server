package com.ject.ziper.domain.user.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.media.Schema.RequiredMode;

@Schema(description = "닉네임 변경 결과")
public record UpdateNicknameResponse(
		@Schema(description = "변경된 닉네임", example = "감자", requiredMode = RequiredMode.REQUIRED) String nickname) {
}
