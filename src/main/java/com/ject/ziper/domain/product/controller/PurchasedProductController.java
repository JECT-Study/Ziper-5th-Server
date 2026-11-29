package com.ject.ziper.domain.product.controller;

import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import com.ject.ziper.domain.product.dto.PurchaseProductResponse;
import com.ject.ziper.domain.product.dto.DeletePurchasedProductsRequest;
import com.ject.ziper.domain.product.dto.PurchasedProductListResponse;
import com.ject.ziper.domain.product.service.PurchasedProductService;
import com.ject.ziper.global.security.JwtUserId;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;

@RestController
@RequestMapping("/api/v1/products")
@Tag(name = "구매 완료", description = "상품 구매 완료 전환 및 구매 완료 목록 API")
public class PurchasedProductController {
	private final PurchasedProductService service;

	public PurchasedProductController(PurchasedProductService service) {
		this.service = service;
	}

	@PostMapping("/{cardId}/purchase")
	@Operation(summary = "상품 구매 완료 전환", description = "본인의 활성 상품 카드 한 건을 구매 완료로 바꾸고 모든 보드 연결을 해제합니다. 일반 보드 및 재발견 대상에서 제외합니다.")
	public ResponseEntity<PurchaseProductResponse> purchase(@Parameter(hidden = true) @AuthenticationPrincipal Jwt jwt,
			@Parameter(description = "구매 완료할 카드 ID") @PathVariable Long cardId) {
		return ResponseEntity.ok(service.purchase(JwtUserId.require(jwt), cardId));
	}

	@GetMapping("/purchased")
	@Operation(summary = "구매 완료 상품 목록", description = "보드별 중복 없이 상품 카드마다 한 번만 반환합니다. 기본은 최초 등록 최신순이며 4종 정렬과 커서 페이지네이션을 지원합니다.")
	public ResponseEntity<PurchasedProductListResponse> getPurchased(
			@Parameter(hidden = true) @AuthenticationPrincipal Jwt jwt,
			@Parameter(description = "RECENT | OLDEST | PRICE_ASC | PRICE_DESC (기본 RECENT)") @RequestParam(required = false) String sort,
			@Parameter(description = "직전 응답의 nextCursor") @RequestParam(required = false) String cursor,
			@Parameter(description = "페이지 크기 1~100 (기본 20)") @RequestParam(required = false) Integer size) {
		return ResponseEntity.ok(service.getPurchased(JwtUserId.require(jwt), sort, cursor, size));
	}

	@DeleteMapping("/purchased")
	@Operation(summary = "구매 완료 상품 휴지통 이동", description = "productIds에 카드 ID를 1개 또는 여러 개 지정합니다. 본인 구매 완료 상품을 한 트랜잭션에서 휴지통으로 옮기며, 하나라도 유효하지 않으면 전체 요청을 거절합니다.")
	@ApiResponse(responseCode = "204", description = "선택한 상품 휴지통 이동 완료")
	public ResponseEntity<Void> deletePurchased(@Parameter(hidden = true) @AuthenticationPrincipal Jwt jwt,
			@RequestBody DeletePurchasedProductsRequest request) {
		service.deletePurchased(JwtUserId.require(jwt), request == null ? null : request.productIds());
		return ResponseEntity.noContent().build();
	}
}
