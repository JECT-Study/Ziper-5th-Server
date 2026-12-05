package com.ject.ziper.domain.rediscovery.service;

import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Objects;

import org.springframework.stereotype.Service;

import com.ject.ziper.domain.file.service.FileImageService;
import com.ject.ziper.domain.product.link.dto.ProductLinkStatusResponse;
import com.ject.ziper.domain.rediscovery.dto.RediscoveryCardListResponse;
import com.ject.ziper.domain.rediscovery.dto.RediscoveryCardResponse;
import com.ject.ziper.domain.rediscovery.repository.RediscoveryQueryRepository.RediscoveryCardRow;
import com.ject.ziper.domain.rediscovery.service.RediscoveryQueryService.RediscoverySnapshot;

/**
 * 읽기 트랜잭션({@link RediscoveryQueryService})이 끝난 뒤 서명 URL을 한 번에 조립한다. 외부 저장소 호출
 * 동안 DB 연결을 잡지 않으며, 이 클래스는 {@code @Transactional}을 붙이지 않는다.
 */
@Service
public class RediscoveryQueryFacade {
	private final RediscoveryQueryService queryService;
	private final FileImageService fileImageService;

	public RediscoveryQueryFacade(RediscoveryQueryService queryService, FileImageService fileImageService) {
		this.queryService = queryService;
		this.fileImageService = fileImageService;
	}

	public RediscoveryCardListResponse getQueue(Long userId) {
		RediscoverySnapshot snapshot = queryService.loadQueue(userId);
		List<Long> fileIds = snapshot.rows().stream().map(RediscoveryCardRow::imageFileId).filter(Objects::nonNull)
				.distinct().toList();
		Map<Long, String> signedUrls = fileIds.isEmpty() ? Map.of() : fileImageService.findSignedUrls(fileIds);

		List<RediscoveryCardResponse> cards = snapshot.rows().stream().map(row -> {
			String imageFileUrl = row.imageFileId() == null ? null : signedUrls.get(row.imageFileId());
			ProductLinkStatusResponse link = new ProductLinkStatusResponse(row.linkStatus(), row.linkCheckedAt(),
					row.linkCheckSource());
			long daysElapsed = row.lastInteractedAt() == null
					? 0L
					: Math.max(0L, Duration.between(row.lastInteractedAt(), snapshot.queriedAt()).toDays());
			return new RediscoveryCardResponse(row.cardId(), row.shop(), row.productTitle(), row.price(), row.memo(),
					row.imageUrl(), imageFileUrl, row.fallbackIcon(), row.imageStatus(), link,
					List.copyOf(snapshot.tagsByCardId().getOrDefault(row.cardId(), List.of())), row.savedBoardCount(),
					daysElapsed, row.rediscoveryStage());
		}).toList();
		return new RediscoveryCardListResponse(cards.size(), cards);
	}
}
