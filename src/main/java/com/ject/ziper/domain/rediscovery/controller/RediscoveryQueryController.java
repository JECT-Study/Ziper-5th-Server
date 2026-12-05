package com.ject.ziper.domain.rediscovery.controller;

import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.ject.ziper.domain.rediscovery.dto.RediscoveryCardListResponse;
import com.ject.ziper.domain.rediscovery.service.RediscoveryQueryFacade;
import com.ject.ziper.global.error.BusinessException;
import com.ject.ziper.global.error.ErrorCode;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.tags.Tag;

@RestController
@RequestMapping("/api/v1/rediscovery")
@Tag(name = "재발견", description = "방치 상품 재발견 스와이프 API")
public class RediscoveryQueryController {
	private static final String MAX_LONG_TEXT = String.valueOf(Long.MAX_VALUE);

	private final RediscoveryQueryFacade queryFacade;

	public RediscoveryQueryController(RediscoveryQueryFacade queryFacade) {
		this.queryFacade = queryFacade;
	}

	@GetMapping("/cards")
	@Operation(summary = "재발견 스와이프 큐 조회", description = "마지막 상세 조회·원본 이동(또는 저장) 후 14일, 유지 선택 후 30일·90일 주기가 도래한 본인의 구매 예정 상품을 조회합니다. 휴지통·구매 완료·원본 삭제(REMOVED) 상품은 제외하고 품절(SOLD_OUT)은 포함합니다. 최근 30일 상품 저장 빈도가 높은 보드에 속한 상품을 먼저 반환하며, 동일 상품은 한 번만 반환합니다. 조회만 하며 재발견 주기는 변경하지 않습니다.")
	public ResponseEntity<RediscoveryCardListResponse> getQueue(
			@Parameter(hidden = true) @AuthenticationPrincipal Jwt jwt) {
		return ResponseEntity.ok(queryFacade.getQueue(extractUserId(jwt)));
	}

	private static Long extractUserId(Jwt jwt) {
		if (jwt == null) {
			throw new BusinessException(ErrorCode.UNAUTHORIZED);
		}
		String subject = jwt.getSubject();
		if (subject == null || subject.isEmpty() || subject.length() > MAX_LONG_TEXT.length()
				|| !subject.chars().allMatch(Character::isDigit)) {
			throw new BusinessException(ErrorCode.UNAUTHORIZED);
		}
		if (subject.length() == MAX_LONG_TEXT.length() && subject.compareTo(MAX_LONG_TEXT) > 0) {
			throw new BusinessException(ErrorCode.UNAUTHORIZED);
		}
		long userId = Long.parseLong(subject);
		if (userId <= 0L) {
			throw new BusinessException(ErrorCode.UNAUTHORIZED);
		}
		return userId;
	}
}
