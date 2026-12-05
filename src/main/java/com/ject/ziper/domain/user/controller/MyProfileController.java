package com.ject.ziper.domain.user.controller;

import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.ject.ziper.domain.user.dto.MyProfileResponse;
import com.ject.ziper.domain.user.dto.UpdateNicknameRequest;
import com.ject.ziper.domain.user.dto.UpdateNicknameResponse;
import com.ject.ziper.domain.user.service.MyProfileService;
import com.ject.ziper.global.error.BusinessException;
import com.ject.ziper.global.error.ErrorCode;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.tags.Tag;

@RestController
@RequestMapping("/api/v1/users/me")
@Tag(name = "마이페이지", description = "내 정보 조회 및 프로필 수정 API")
public class MyProfileController {
	private static final String MAX_LONG_TEXT = String.valueOf(Long.MAX_VALUE);

	private final MyProfileService profileService;

	public MyProfileController(MyProfileService profileService) {
		this.profileService = profileService;
	}

	@GetMapping
	@Operation(summary = "내 정보 조회", description = "로그인한 회원의 닉네임, 이메일(이메일 미제공 소셜 계정은 null), 가입 유형, 비밀번호 보유 여부, 약관 동의 상태를 조회합니다. 개인정보이므로 캐시하지 않습니다(Cache-Control: no-store).")
	public ResponseEntity<MyProfileResponse> getMyProfile(@Parameter(hidden = true) @AuthenticationPrincipal Jwt jwt) {
		return ResponseEntity.ok().cacheControl(CacheControl.noStore())
				.body(profileService.getMyProfile(extractUserId(jwt)));
	}

	@PatchMapping("/nickname")
	@Operation(summary = "닉네임 변경", description = "한글·영문·숫자 2~10자(공백·특수문자 불가) 규칙과 다른 회원과의 중복을 검사한 뒤 닉네임을 변경합니다. 현재 닉네임과 같으면 변경 없이 성공합니다. 형식 오류는 400 INVALID_NICKNAME, 중복은 409 DUPLICATE_NICKNAME입니다.")
	public ResponseEntity<UpdateNicknameResponse> changeNickname(
			@Parameter(hidden = true) @AuthenticationPrincipal Jwt jwt, @RequestBody UpdateNicknameRequest request) {
		return ResponseEntity
				.ok(profileService.changeNickname(extractUserId(jwt), request == null ? null : request.nickname()));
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
