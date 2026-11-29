package com.ject.ziper.domain.rediscovery.controller;

import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.ject.ziper.domain.rediscovery.dto.RediscoveryReportRequest;
import com.ject.ziper.domain.rediscovery.dto.RediscoveryReportResponse;
import com.ject.ziper.domain.rediscovery.service.RediscoveryReportService;
import com.ject.ziper.global.error.BusinessException;
import com.ject.ziper.global.error.ErrorCode;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.tags.Tag;

@RestController
@RequestMapping("/api/v1/rediscovery")
@Tag(name = "재발견", description = "방치 상품 재발견 스와이프 API")
public class RediscoveryReportController {
	private static final String MAX_LONG_TEXT = String.valueOf(Long.MAX_VALUE);

	private final RediscoveryReportService reportService;

	public RediscoveryReportController(RediscoveryReportService reportService) {
		this.reportService = reportService;
	}

	@PostMapping("/report")
	@Operation(summary = "재발견 세션 완료 리포트 집계", description = "세션 동안 처리한 카드와 최종 액션(KEEP·PURCHASE·DELETE) 목록으로 처리·유지·구매 완료·삭제 상품 수와 정리한 위시 금액(삭제한 상품의 저장 가격 합계)을 계산합니다. 세션을 저장하지 않고 카드 상태도 바꾸지 않습니다. 방금 삭제·구매 완료한 카드도 본인 소유이면 집계합니다. 카드 ID 중복·허용하지 않은 액션은 400, 본인 소유가 아니거나 없는 카드가 있으면 404입니다.")
	public ResponseEntity<RediscoveryReportResponse> summarize(
			@Parameter(hidden = true) @AuthenticationPrincipal Jwt jwt, @RequestBody RediscoveryReportRequest request) {
		return ResponseEntity.ok(reportService.summarize(extractUserId(jwt), request == null ? null : request.items()));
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
