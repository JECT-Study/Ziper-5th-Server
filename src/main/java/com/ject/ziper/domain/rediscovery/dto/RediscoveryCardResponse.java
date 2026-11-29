package com.ject.ziper.domain.rediscovery.dto;

import java.util.List;

import com.ject.ziper.domain.product.entity.FallbackIcon;
import com.ject.ziper.domain.product.entity.ProductImageStatus;
import com.ject.ziper.domain.product.link.dto.ProductLinkStatusResponse;
import com.ject.ziper.domain.tag.dto.TagResponse;

import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.media.Schema.RequiredMode;

@Schema(description = "재발견 스와이프 카드")
public record RediscoveryCardResponse(
		@Schema(description = "상품 카드 ID", example = "1", requiredMode = RequiredMode.REQUIRED) Long cardId,
		@Schema(description = "쇼핑몰명 (미지원 몰 또는 미입력 시 null)", example = "무신사", nullable = true) String shop,
		@Schema(description = "상품명", example = "오버핏 코튼 티셔츠", requiredMode = RequiredMode.REQUIRED) String productTitle,
		@Schema(description = "상품 가격 (KRW 원 단위)", example = "29000", requiredMode = RequiredMode.REQUIRED) Long price,
		@Schema(description = "한 줄 메모 (없으면 null)", example = "세일할 때 구매하기", nullable = true) String memo,
		@Schema(description = "원본 외부 이미지 URL (없으면 null)", example = "https://image.msscdn.net/images/goods/1234567.jpg", nullable = true) String imageUrl,
		@Schema(description = "자체 저장소 썸네일 Signed URL (파일이 없으면 null)", example = "https://storage.example/signed/thumbnails/2026/11/abc.webp", nullable = true) String imageFileUrl,
		@Schema(description = "카테고리 대체 아이콘 (없으면 null)", example = "TOP", nullable = true) FallbackIcon fallbackIcon,
		@Schema(description = "이미지 미러링/준비 상태 (NONE | PENDING | READY | FAILED)", example = "READY", requiredMode = RequiredMode.REQUIRED) ProductImageStatus imageStatus,
		@Schema(description = "공유 상품 링크 상태 정보 (품절 SOLD_OUT 포함, REMOVED는 큐에서 제외)", requiredMode = RequiredMode.REQUIRED) ProductLinkStatusResponse link,
		@Schema(description = "해시태그 목록 (기본 태그 우선, ID 오름차순)", requiredMode = RequiredMode.REQUIRED) List<TagResponse> tags,
		@Schema(description = "상품이 담긴 활성 보드 수", example = "2", requiredMode = RequiredMode.REQUIRED) int savedBoardCount,
		@Schema(description = "마지막 상세 조회·원본 이동·저장 시점부터 경과한 일수 (내림)", example = "15", requiredMode = RequiredMode.REQUIRED) long daysElapsed,
		@Schema(description = "재발견 주기 단계 (0=14일, 1=30일, 2=90일)", example = "0", requiredMode = RequiredMode.REQUIRED) int rediscoveryStage) {
}
