package com.ject.ziper.domain.rediscovery.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.media.Schema.RequiredMode;

@Schema(description = "재발견 세션 완료 리포트")
public record RediscoveryReportResponse(
		@Schema(description = "처리한 상품 수", example = "5", requiredMode = RequiredMode.REQUIRED) int totalProcessedCount,
		@Schema(description = "유지한 상품 수", example = "2", requiredMode = RequiredMode.REQUIRED) int keepCount,
		@Schema(description = "구매 완료한 상품 수", example = "1", requiredMode = RequiredMode.REQUIRED) int purchaseCount,
		@Schema(description = "삭제한 상품 수", example = "2", requiredMode = RequiredMode.REQUIRED) int deleteCount,
		@Schema(description = "정리한 위시 금액: 삭제한 상품의 저장 가격 합계 (KRW, 0건이면 0)", example = "66500", requiredMode = RequiredMode.REQUIRED) long deleteTotalPrice) {
}
