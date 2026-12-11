package com.ject.ziper.domain.rediscovery.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.media.Schema.RequiredMode;

@Schema(description = "재발견 액션 응답")
public record RediscoveryActionResponse(
		@Schema(description = "상품 카드 ID", example = "1", requiredMode = RequiredMode.REQUIRED) Long cardId,
		@Schema(description = "재발견 액션 (KEEP | PURCHASE | DELETE)", example = "KEEP", requiredMode = RequiredMode.REQUIRED) RediscoveryAction action,
		@Schema(description = "반영된 활성 보드 수 (처리 전 활성 보드 연결 수)", example = "2", requiredMode = RequiredMode.REQUIRED) int affectedBoardCount,
		@Schema(description = "KEEP 일 때 다음 재발견까지 일수 (30 | 90), 그 외 null", example = "30", nullable = true) Integer nextRediscoveryDays) {
}
