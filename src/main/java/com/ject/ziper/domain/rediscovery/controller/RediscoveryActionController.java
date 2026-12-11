package com.ject.ziper.domain.rediscovery.controller;

import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.ject.ziper.domain.rediscovery.dto.RediscoveryActionRequest;
import com.ject.ziper.domain.rediscovery.dto.RediscoveryActionResponse;
import com.ject.ziper.domain.rediscovery.service.RediscoveryActionService;
import com.ject.ziper.global.security.JwtUserId;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.tags.Tag;

@RestController
@RequestMapping("/api/v1/rediscovery")
@Tag(name = "재발견", description = "방치 상품 재발견 스와이프 API")
public class RediscoveryActionController {
	private final RediscoveryActionService actionService;

	public RediscoveryActionController(RediscoveryActionService actionService) {
		this.actionService = actionService;
	}

	@PostMapping("/cards/{cardId}/actions")
	@Operation(summary = "재발견 스와이프 액션", description = "본인의 구매 예정 카드에 유지(KEEP)·구매 완료(PURCHASE)·삭제(DELETE)를 반영합니다. 유지는 재발견 주기를 1차 30일, 2차 이후 90일로 늘리고, 구매 완료·삭제는 상품 상세의 구매 완료·삭제와 같게 모든 보드에 반영합니다(삭제는 30일 휴지통). 없거나 타인·휴지통 카드는 404, 이미 구매 완료된 카드는 409입니다.")
	public ResponseEntity<RediscoveryActionResponse> apply(@Parameter(hidden = true) @AuthenticationPrincipal Jwt jwt,
			@Parameter(description = "상품 카드 ID", example = "1") @PathVariable Long cardId,
			@RequestBody RediscoveryActionRequest request) {
		return ResponseEntity
				.ok(actionService.apply(JwtUserId.require(jwt), cardId, request == null ? null : request.action()));
	}
}
