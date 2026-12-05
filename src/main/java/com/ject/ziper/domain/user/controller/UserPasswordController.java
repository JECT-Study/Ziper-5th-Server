package com.ject.ziper.domain.user.controller;

import jakarta.validation.Valid;

import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.ject.ziper.domain.user.dto.ChangePasswordRequest;
import com.ject.ziper.domain.user.service.UserPasswordService;
import com.ject.ziper.global.security.JwtUserId;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;

@RestController
@RequestMapping("/api/v1/users/me")
@Tag(name = "회원")
public class UserPasswordController {
	private final UserPasswordService userPasswordService;

	public UserPasswordController(UserPasswordService userPasswordService) {
		this.userPasswordService = userPasswordService;
	}

	@PatchMapping("/password")
	@Operation(summary = "비밀번호 변경", description = "이메일 가입 계정의 현재 비밀번호를 검증한 뒤 새 비밀번호로 변경합니다. 소셜 전용 계정은 변경할 수 없습니다.")
	public ResponseEntity<Void> changePassword(@AuthenticationPrincipal Jwt jwt,
			@Valid @RequestBody ChangePasswordRequest request) {
		userPasswordService.changePassword(JwtUserId.require(jwt), request.currentPassword(), request.newPassword());
		return ResponseEntity.noContent().cacheControl(CacheControl.noStore()).build();
	}
}
