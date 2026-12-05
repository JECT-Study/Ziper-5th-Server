package com.ject.ziper.domain.product.dto;

import java.util.List;

import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.media.Schema.RequiredMode;

@Schema(description = "구매 완료 상품을 휴지통으로 이동하는 요청")
public record DeletePurchasedProductsRequest(
		@Schema(description = "휴지통으로 이동할 본인 구매 완료 카드 ID (1개 이상)", example = "[1, 2]", requiredMode = RequiredMode.REQUIRED) List<Long> productIds) {
}
