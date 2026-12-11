package com.ject.ziper.domain.rediscovery.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.media.Schema.RequiredMode;

@Schema(description = "재발견 액션 요청")
public record RediscoveryActionRequest(
		@Schema(description = "재발견 액션 (KEEP | PURCHASE | DELETE)", example = "KEEP", requiredMode = RequiredMode.REQUIRED) RediscoveryAction action) {
}
