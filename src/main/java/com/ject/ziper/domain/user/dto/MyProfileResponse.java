package com.ject.ziper.domain.user.dto;

import java.time.Instant;

import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.media.Schema.RequiredMode;

@Schema(description = "마이페이지 내 정보")
public record MyProfileResponse(
		@Schema(description = "회원 ID", example = "1", requiredMode = RequiredMode.REQUIRED) Long userId,
		@Schema(description = "닉네임", example = "감자", requiredMode = RequiredMode.REQUIRED) String nickname,
		@Schema(description = "이메일 (이메일을 제공하지 않은 소셜 계정은 null)", example = "member@example.com", nullable = true) String email,
		@Schema(description = "가입 유형 (EMAIL | KAKAO | NAVER | APPLE)", example = "EMAIL", requiredMode = RequiredMode.REQUIRED) AuthProvider authProvider,
		@Schema(description = "비밀번호 보유 여부 (비밀번호 변경 메뉴 노출 판단용)", example = "true", requiredMode = RequiredMode.REQUIRED) boolean hasPassword,
		@Schema(description = "약관 동의 상태", requiredMode = RequiredMode.REQUIRED) Agreements agreements) {

	/** 마이페이지에 표시하는 가입 유형. */
	public enum AuthProvider {
		EMAIL,
		KAKAO,
		NAVER,
		APPLE
	}

	@Schema(description = "약관 동의 상태")
	public record Agreements(
			@Schema(description = "서비스 이용약관 동의 여부", example = "true", requiredMode = RequiredMode.REQUIRED) boolean termsOfService,
			@Schema(description = "개인정보 처리방침 동의 여부", example = "true", requiredMode = RequiredMode.REQUIRED) boolean privacyPolicy,
			@Schema(description = "마케팅 정보 수신 동의 여부", example = "false", requiredMode = RequiredMode.REQUIRED) boolean marketing,
			@Schema(description = "서비스 이용약관 동의 시각 (UTC ISO-8601, 미동의 시 null)", example = "2026-11-21T06:00:00Z", nullable = true) Instant termsAgreedAt,
			@Schema(description = "개인정보 처리방침 동의 시각 (UTC ISO-8601, 미동의 시 null)", example = "2026-11-21T06:00:00Z", nullable = true) Instant privacyAgreedAt,
			@Schema(description = "마케팅 동의 시각 (UTC ISO-8601, 미동의 시 null)", example = "2026-11-21T06:00:00Z", nullable = true) Instant marketingAgreedAt) {
	}
}
