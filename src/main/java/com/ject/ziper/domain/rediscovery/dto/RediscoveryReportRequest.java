package com.ject.ziper.domain.rediscovery.dto;

import java.util.List;

import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.media.Schema.RequiredMode;

@Schema(description = "재발견 세션 완료 리포트 집계 요청")
public record RediscoveryReportRequest(
		@Schema(description = "세션 동안 처리한 카드와 최종 액션 목록 (최대 1,000개, 카드 ID 중복 불가)", requiredMode = RequiredMode.REQUIRED) List<Item> items) {

	@Schema(description = "처리한 카드와 최종 액션")
	public record Item(
			@Schema(description = "상품 카드 ID", example = "10", requiredMode = RequiredMode.REQUIRED) Long cardId,
			@Schema(description = "최종 액션 (KEEP | PURCHASE | DELETE)", example = "DELETE", requiredMode = RequiredMode.REQUIRED) RediscoveryAction action) {
	}
}
