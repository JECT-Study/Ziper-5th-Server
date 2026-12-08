package com.ject.ziper.domain.user.dto;

/** 회원 탈퇴 사유. 화면 문구가 바뀌어도 통계가 유지되도록 코드로 저장한다. */
public enum WithdrawalReason {
	/** 앱을 자주 사용하지 않아요 / 앱 방문을 잘 하지 않아요 */
	RARELY_USED,
	/** 원하는 기능을 찾기 어려워요 / 앱 사용성이 불만족스러워요 */
	HARD_TO_USE,
	/** 상품 저장 과정이 불편해요 */
	INCONVENIENT_SAVING,
	/** 기타 (직접 입력) */
	OTHER
}
