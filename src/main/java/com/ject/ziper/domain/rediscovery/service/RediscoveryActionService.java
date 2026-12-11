package com.ject.ziper.domain.rediscovery.service;

import java.time.Clock;
import java.time.Instant;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.ject.ziper.domain.product.entity.ProductCard;
import com.ject.ziper.domain.product.entity.ProductCardStatus;
import com.ject.ziper.domain.product.entity.UserCardEvent;
import com.ject.ziper.domain.product.entity.UserCardEventType;
import com.ject.ziper.domain.product.repository.ProductCardRepository;
import com.ject.ziper.domain.product.repository.PurchasedProductRepository;
import com.ject.ziper.domain.product.repository.UserCardEventRepository;
import com.ject.ziper.domain.product.service.ProductCardDetailService;
import com.ject.ziper.domain.product.service.PurchasedProductService;
import com.ject.ziper.domain.rediscovery.dto.RediscoveryAction;
import com.ject.ziper.domain.rediscovery.dto.RediscoveryActionResponse;
import com.ject.ziper.global.error.BusinessException;
import com.ject.ziper.global.error.ErrorCode;
import com.ject.ziper.global.persistence.AdvisoryLockRepository;

/**
 * 재발견 스와이프 액션을 처리한다. 구매 완료와 삭제는 상세 화면과 같은 서비스를 같은 트랜잭션에서 호출해 동작을 일치시키고, 유지는 재발견
 * 주기를 30일(1차)·90일(2차 이후)로 늘린다. 모든 액션은 재발견 이벤트를 기록한다.
 */
@Service
public class RediscoveryActionService {
	private final ProductCardRepository cards;
	private final PurchasedProductRepository purchased;
	private final UserCardEventRepository events;
	private final PurchasedProductService purchaseService;
	private final ProductCardDetailService detailService;
	private final AdvisoryLockRepository locks;
	private final Clock clock;

	@Autowired
	public RediscoveryActionService(ProductCardRepository cards, PurchasedProductRepository purchased,
			UserCardEventRepository events, PurchasedProductService purchaseService,
			ProductCardDetailService detailService, AdvisoryLockRepository locks) {
		this(cards, purchased, events, purchaseService, detailService, locks, Clock.systemUTC());
	}

	public RediscoveryActionService(ProductCardRepository cards, PurchasedProductRepository purchased,
			UserCardEventRepository events, PurchasedProductService purchaseService,
			ProductCardDetailService detailService, AdvisoryLockRepository locks, Clock clock) {
		this.cards = cards;
		this.purchased = purchased;
		this.events = events;
		this.purchaseService = purchaseService;
		this.detailService = detailService;
		this.locks = locks;
		this.clock = clock;
	}

	@Transactional
	public RediscoveryActionResponse apply(Long userId, Long cardId, RediscoveryAction action) {
		if (action == null) {
			throw new BusinessException(ErrorCode.INVALID_REQUEST);
		}
		if (cardId == null || cardId <= 0L) {
			throw new BusinessException(ErrorCode.PRODUCT_CARD_NOT_FOUND);
		}
		// 구매 완료·상세 삭제와 같은 순서로 잠근다. 같은 트랜잭션의 advisory lock은 재진입한다.
		locks.lock("board:" + userId);
		locks.lock("product-card:" + userId);
		ProductCard card = cards.findByIdAndUserIdAndDeletedFalse(cardId, userId)
				.orElseThrow(() -> new BusinessException(ErrorCode.PRODUCT_CARD_NOT_FOUND));
		if (card.getStatus() != ProductCardStatus.PLANNED) {
			throw new BusinessException(ErrorCode.CONFLICT);
		}
		int affectedBoardCount = purchased.countActiveBoards(userId, cardId);
		Integer nextRediscoveryDays = null;
		switch (action) {
			case KEEP -> nextRediscoveryDays = keep(userId, cardId);
			case PURCHASE -> purchaseService.purchase(userId, cardId);
			case DELETE -> detailService.deleteProductCard(userId, cardId);
		}
		events.save(UserCardEvent.create(userId, cardId, eventType(action), clock.instant()));
		return new RediscoveryActionResponse(cardId, action, affectedBoardCount, nextRediscoveryDays);
	}

	private int keep(Long userId, Long cardId) {
		ProductCard card = cards.findLockedByIdAndUserIdAndDeletedFalse(cardId, userId)
				.orElseThrow(() -> new BusinessException(ErrorCode.PRODUCT_CARD_NOT_FOUND));
		Instant now = clock.instant();
		card.extendRediscoveryCycle(now);
		cards.saveAndFlush(card);
		return card.getRediscoveryStage() == 1
				? (int) ProductCard.STAGE_1_REDISCOVERY_INTERVAL.toDays()
				: (int) ProductCard.STAGE_2_REDISCOVERY_INTERVAL.toDays();
	}

	private static UserCardEventType eventType(RediscoveryAction action) {
		return switch (action) {
			case KEEP -> UserCardEventType.REDISCOVERY_KEEP;
			case PURCHASE -> UserCardEventType.REDISCOVERY_PURCHASE;
			case DELETE -> UserCardEventType.REDISCOVERY_DELETE;
		};
	}
}
