package com.ject.ziper.domain.user.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.media.Schema.RequiredMode;

@Schema(description = "회원 탈퇴 요청")
public record WithdrawUserRequest(
		@Schema(description = "탈퇴 사유 (RARELY_USED: 앱을 자주 사용하지 않아요 | HARD_TO_USE: 원하는 기능을 찾기 어려워요 | INCONVENIENT_SAVING: 상품 저장 과정이 불편해요 | OTHER: 기타)", example = "OTHER", requiredMode = RequiredMode.REQUIRED) WithdrawalReason reason,
		@Schema(description = "기타 사유 직접 입력 (reason이 OTHER일 때 필수, 앞뒤 공백 제거 후 1~100자. 다른 사유에서는 무시)", example = "필요한 기능이 없어 사용하지 않아요", nullable = true) String reasonDetail) {
}
