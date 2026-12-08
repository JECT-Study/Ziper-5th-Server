package com.ject.ziper.domain.user.controller;

import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.ject.ziper.domain.user.dto.WithdrawUserRequest;
import com.ject.ziper.domain.user.service.UserWithdrawalService;
import com.ject.ziper.global.security.JwtUserId;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;

@RestController
@RequestMapping("/api/v1/users/me")
@Tag(name = "회원")
public class UserWithdrawalController {
	private final UserWithdrawalService withdrawalService;

	public UserWithdrawalController(UserWithdrawalService withdrawalService) {
		this.withdrawalService = withdrawalService;
	}

	@DeleteMapping
	@Operation(summary = "회원 탈퇴", description = "탈퇴 사유 1개(OTHER는 직접 입력 필수)를 받아 계정과 모든 보드·상품 카드·메모/태그·휴지통·세션 데이터를 30일 유예 없이 즉시 영구 삭제합니다. 삭제 즉시 기존 토큰은 401이 되며, 같은 이메일 또는 같은 소셜 계정은 24시간 동안 다시 가입할 수 없습니다(403 REJOIN_RESTRICTED). 사유는 회원을 식별할 수 없는 통계로만 저장합니다.")
	@ApiResponse(responseCode = "204", description = "탈퇴 완료")
	public ResponseEntity<Void> withdraw(@Parameter(hidden = true) @AuthenticationPrincipal Jwt jwt,
			@RequestBody WithdrawUserRequest request) {
		withdrawalService.withdraw(JwtUserId.require(jwt), request == null ? null : request.reason(),
				request == null ? null : request.reasonDetail());
		return ResponseEntity.noContent().build();
	}
}
