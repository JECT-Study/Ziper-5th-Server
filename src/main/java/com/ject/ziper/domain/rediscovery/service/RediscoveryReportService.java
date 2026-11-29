package com.ject.ziper.domain.rediscovery.service;

import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.ject.ziper.domain.rediscovery.dto.RediscoveryReportRequest.Item;
import com.ject.ziper.domain.rediscovery.dto.RediscoveryReportResponse;
import com.ject.ziper.domain.rediscovery.repository.RediscoveryReportRepository;
import com.ject.ziper.global.error.BusinessException;
import com.ject.ziper.global.error.ErrorCode;

/**
 * 재발견 세션 완료 리포트를 세션 테이블 없이 요청 목록으로 집계한다. 액션은 클라이언트가 이미 처리한 결과이므로 카드 상태와 대조하지
 * 않고, 금액은 서버에 저장된 현재 가격을 사용한다.
 */
@Service
public class RediscoveryReportService {
	public static final int MAX_ITEMS = 1_000;

	private final RediscoveryReportRepository repository;

	public RediscoveryReportService(RediscoveryReportRepository repository) {
		this.repository = repository;
	}

	@Transactional(readOnly = true)
	public RediscoveryReportResponse summarize(Long userId, List<Item> items) {
		if (userId == null || userId <= 0L) {
			throw new BusinessException(ErrorCode.UNAUTHORIZED);
		}
		List<Long> cardIds = validateItems(items);
		if (cardIds.isEmpty()) {
			return new RediscoveryReportResponse(0, 0, 0, 0, 0L);
		}
		Map<Long, Long> prices = repository.findOwnedCardPrices(userId, cardIds);
		if (prices.size() != cardIds.size()) {
			throw new BusinessException(ErrorCode.PRODUCT_CARD_NOT_FOUND);
		}

		int keepCount = 0;
		int purchaseCount = 0;
		int deleteCount = 0;
		long deleteTotalPrice = 0L;
		for (Item item : items) {
			switch (item.action()) {
				case KEEP -> keepCount++;
				case PURCHASE -> purchaseCount++;
				case DELETE -> {
					deleteCount++;
					deleteTotalPrice += prices.get(item.cardId());
				}
			}
		}
		return new RediscoveryReportResponse(items.size(), keepCount, purchaseCount, deleteCount, deleteTotalPrice);
	}

	private static List<Long> validateItems(List<Item> items) {
		if (items == null || items.size() > MAX_ITEMS) {
			throw new BusinessException(ErrorCode.INVALID_REQUEST);
		}
		Set<Long> seen = new HashSet<>();
		for (Item item : items) {
			if (item == null || item.action() == null || item.cardId() == null || item.cardId() <= 0L
					|| !seen.add(item.cardId())) {
				throw new BusinessException(ErrorCode.INVALID_REQUEST);
			}
		}
		return List.copyOf(seen);
	}
}
