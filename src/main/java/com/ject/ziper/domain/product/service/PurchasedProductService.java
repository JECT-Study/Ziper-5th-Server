package com.ject.ziper.domain.product.service;

import java.time.Clock;
import java.util.List;
import java.util.Map;
import java.util.Objects;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import com.ject.ziper.domain.file.service.FileImageService;
import com.ject.ziper.domain.product.dto.PurchaseProductResponse;
import com.ject.ziper.domain.product.dto.PurchasedProductCursor;
import com.ject.ziper.domain.product.dto.PurchasedProductItemResponse;
import com.ject.ziper.domain.product.dto.PurchasedProductListResponse;
import com.ject.ziper.domain.product.dto.PurchasedProductSort;
import com.ject.ziper.domain.product.entity.ProductCard;
import com.ject.ziper.domain.product.entity.ProductCardStatus;
import com.ject.ziper.domain.product.repository.ProductCardRepository;
import com.ject.ziper.domain.product.repository.PurchasedProductRepository;
import com.ject.ziper.domain.product.repository.PurchasedProductRepository.PurchasedRow;
import com.ject.ziper.global.error.BusinessException;
import com.ject.ziper.global.error.ErrorCode;
import com.ject.ziper.global.persistence.AdvisoryLockRepository;

@Service
public class PurchasedProductService {
	private static final int DEFAULT_PAGE_SIZE = 20;
	private static final int MAX_PAGE_SIZE = 100;

	private final ProductCardRepository cards;
	private final PurchasedProductRepository purchased;
	private final AdvisoryLockRepository locks;
	private final FileImageService images;
	private final TransactionTemplate readTransaction;
	private final Clock clock;

	@Autowired
	public PurchasedProductService(ProductCardRepository cards, PurchasedProductRepository purchased,
			AdvisoryLockRepository locks, FileImageService images, PlatformTransactionManager transactions) {
		this(cards, purchased, locks, images, transactions, Clock.systemUTC());
	}

	public PurchasedProductService(ProductCardRepository cards, PurchasedProductRepository purchased,
			AdvisoryLockRepository locks, FileImageService images, PlatformTransactionManager transactions,
			Clock clock) {
		this.cards = cards;
		this.purchased = purchased;
		this.locks = locks;
		this.images = images;
		this.readTransaction = new TransactionTemplate(transactions);
		this.readTransaction.setReadOnly(true);
		this.clock = clock;
	}

	@Transactional
	public PurchaseProductResponse purchase(Long userId, Long cardId) {
		if (cardId == null || cardId <= 0L) {
			throw new BusinessException(ErrorCode.PRODUCT_CARD_NOT_FOUND);
		}
		locks.lock(ProductCardRegistrationService.PRODUCT_CARD_LOCK_PREFIX + userId);
		ProductCard card = cards.findLockedByIdAndUserIdAndDeletedFalse(cardId, userId)
				.orElseThrow(() -> new BusinessException(ErrorCode.PRODUCT_CARD_NOT_FOUND));
		if (card.getStatus() != ProductCardStatus.PURCHASED) {
			card.markPurchased(clock.instant());
			cards.saveAndFlush(card);
		}
		return new PurchaseProductResponse(cardId, ProductCardStatus.PURCHASED,
				purchased.countActiveBoards(userId, cardId));
	}

	public PurchasedProductListResponse getPurchased(Long userId, String sort, String cursor, Integer size) {
		PurchasedPage page = readTransaction.execute(status -> loadPurchased(userId, sort, cursor, size));
		Map<Long, String> signed = images.findSignedUrls(
				page.rows().stream().map(PurchasedRow::imageFileId).filter(Objects::nonNull).distinct().toList());
		List<PurchasedProductItemResponse> items = page.rows().stream().map(row -> {
			String signedUrl = row.imageFileId() == null ? null : signed.get(row.imageFileId());
			String imageUrl = signedUrl != null ? signedUrl : row.imageUrl();
			return new PurchasedProductItemResponse(row.cardId(), row.productUrl(), row.shop(), row.productTitle(),
					row.price(), imageUrl, row.fallbackIcon(), row.tag(), row.createdAt());
		}).toList();
		return new PurchasedProductListResponse(page.totalCount(), items, page.nextCursor(), page.nextCursor() != null);
	}

	private PurchasedPage loadPurchased(Long userId, String rawSort, String rawCursor, Integer rawSize) {
		PurchasedProductSort sort = resolveSort(rawSort);
		PurchasedProductCursor cursor = PurchasedProductCursor.parse(rawCursor, sort);
		int size = resolveSize(rawSize);
		int count = purchased.countPurchased(userId);
		List<PurchasedRow> rows = purchased.findPurchased(userId, sort, cursor, size + 1);
		String nextCursor = null;
		if (rows.size() > size) {
			rows = rows.subList(0, size);
			PurchasedRow last = rows.getLast();
			nextCursor = new PurchasedProductCursor(last.createdAt(), last.cardId(), last.price()).encode(sort);
		}
		return new PurchasedPage(count, rows, nextCursor);
	}

	public record PurchasedPage(int totalCount, List<PurchasedRow> rows, String nextCursor) {
	}

	private static PurchasedProductSort resolveSort(String rawSort) {
		if (rawSort == null) {
			return PurchasedProductSort.RECENT;
		}
		return PurchasedProductSort.fromValue(rawSort)
				.orElseThrow(() -> new BusinessException(ErrorCode.INVALID_REQUEST));
	}

	private static int resolveSize(Integer rawSize) {
		if (rawSize == null) {
			return DEFAULT_PAGE_SIZE;
		}
		if (rawSize < 1 || rawSize > MAX_PAGE_SIZE) {
			throw new BusinessException(ErrorCode.INVALID_REQUEST);
		}
		return rawSize;
	}
}
