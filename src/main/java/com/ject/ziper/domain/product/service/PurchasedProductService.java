package com.ject.ziper.domain.product.service;

import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import com.ject.ziper.domain.file.service.FileImageService;
import com.ject.ziper.domain.file.service.ImageMirrorService;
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
	private final ImageMirrorService imageMirrorService;
	private final TransactionTemplate readTransaction;
	private final Clock clock;

	@Autowired
	public PurchasedProductService(ProductCardRepository cards, PurchasedProductRepository purchased,
			AdvisoryLockRepository locks, FileImageService images, ImageMirrorService imageMirrorService,
			PlatformTransactionManager transactions) {
		this(cards, purchased, locks, images, imageMirrorService, transactions, Clock.systemUTC());
	}

	public PurchasedProductService(ProductCardRepository cards, PurchasedProductRepository purchased,
			AdvisoryLockRepository locks, FileImageService images, ImageMirrorService imageMirrorService,
			PlatformTransactionManager transactions, Clock clock) {
		this.cards = cards;
		this.purchased = purchased;
		this.locks = locks;
		this.images = images;
		this.imageMirrorService = imageMirrorService;
		this.readTransaction = new TransactionTemplate(transactions);
		this.readTransaction.setReadOnly(true);
		this.clock = clock;
	}

	@Transactional
	public PurchaseProductResponse purchase(Long userId, Long cardId) {
		if (cardId == null || cardId <= 0L) {
			throw new BusinessException(ErrorCode.PRODUCT_CARD_NOT_FOUND);
		}
		locks.lock("board:" + userId);
		locks.lock(ProductCardRegistrationService.PRODUCT_CARD_LOCK_PREFIX + userId);
		ProductCard card = cards.findLockedByIdAndUserIdAndDeletedFalse(cardId, userId)
				.orElseThrow(() -> new BusinessException(ErrorCode.PRODUCT_CARD_NOT_FOUND));
		Instant now = clock.instant();
		int affectedBoardCount = purchased.countActiveBoards(userId, cardId);
		purchased.softDeleteActiveBoardLinks(cardId, now);
		if (card.getStatus() != ProductCardStatus.PURCHASED) {
			card.markPurchased(now);
			cards.saveAndFlush(card);
		}
		return new PurchaseProductResponse(cardId, ProductCardStatus.PURCHASED, affectedBoardCount);
	}

	@Transactional
	public void deletePurchased(Long userId, List<Long> productIds) {
		if (productIds == null || productIds.isEmpty() || productIds.stream().anyMatch(id -> id == null || id <= 0L)) {
			throw new BusinessException(ErrorCode.INVALID_PRODUCT_CARD_INPUT);
		}
		List<Long> distinctIds = new ArrayList<>(new LinkedHashSet<>(productIds));
		distinctIds.sort(Long::compareTo);
		locks.lock("board:" + userId);
		locks.lock(ProductCardRegistrationService.PRODUCT_CARD_LOCK_PREFIX + userId);
		List<ProductCard> selected = new ArrayList<>();
		for (Long cardId : distinctIds) {
			ProductCard card = cards.findLockedByIdAndUserIdAndDeletedFalse(cardId, userId)
					.orElseThrow(() -> new BusinessException(ErrorCode.PRODUCT_CARD_NOT_FOUND));
			if (card.getStatus() != ProductCardStatus.PURCHASED) {
				throw new BusinessException(ErrorCode.PRODUCT_CARD_NOT_FOUND);
			}
			selected.add(card);
		}
		Instant now = clock.instant();
		for (ProductCard card : selected) {
			imageMirrorService.lockActiveJobsForCard(card.getId());
			imageMirrorService.cancelPendingMirrorJobs(card.getId());
			purchased.softDeleteActiveBoardLinks(card.getId(), now);
			card.softDelete(now);
		}
		cards.saveAllAndFlush(selected);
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
