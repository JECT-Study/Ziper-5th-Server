package com.ject.ziper.domain.rediscovery.dto;

import java.util.List;

import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.media.Schema.RequiredMode;

@Schema(description = "재발견 스와이프 큐 응답")
public record RediscoveryCardListResponse(
		@Schema(description = "재발견 대상 상품 수 (홈 재발견 대기 수와 같은 조건, 0이면 대상 없음)", example = "3", requiredMode = RequiredMode.REQUIRED) int totalCount,
		@Schema(description = "노출 순서대로 정렬한 재발견 카드 목록", requiredMode = RequiredMode.REQUIRED) List<RediscoveryCardResponse> cards) {
}
