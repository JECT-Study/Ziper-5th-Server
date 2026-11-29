package com.ject.ziper.domain.rediscovery.service;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.ject.ziper.domain.rediscovery.repository.RediscoveryQueryRepository;
import com.ject.ziper.domain.rediscovery.repository.RediscoveryQueryRepository.RediscoveryCardRow;
import com.ject.ziper.domain.tag.dto.TagResponse;
import com.ject.ziper.global.error.BusinessException;
import com.ject.ziper.global.error.ErrorCode;

@Service
public class RediscoveryQueryService {
	/** 보드 저장 빈도를 집계하는 최근 기간. */
	public static final Duration BOARD_FREQUENCY_WINDOW = Duration.ofDays(30);

	private final RediscoveryQueryRepository repository;
	private final Clock clock;

	@Autowired
	public RediscoveryQueryService(RediscoveryQueryRepository repository) {
		this(repository, Clock.systemUTC());
	}

	public RediscoveryQueryService(RediscoveryQueryRepository repository, Clock clock) {
		this.repository = repository;
		this.clock = clock;
	}

	@Transactional(readOnly = true)
	public RediscoverySnapshot loadQueue(Long userId) {
		if (userId == null || userId <= 0L) {
			throw new BusinessException(ErrorCode.UNAUTHORIZED);
		}
		Instant now = clock.instant();
		List<RediscoveryCardRow> rows = repository.findCandidates(userId, now, now.minus(BOARD_FREQUENCY_WINDOW));
		Map<Long, List<TagResponse>> tags = repository
				.findTagsByCardIds(rows.stream().map(RediscoveryCardRow::cardId).toList());
		return new RediscoverySnapshot(now, rows, tags);
	}

	/** 읽기 트랜잭션 안에서 조회한 재발견 큐 원본 행. 서명 URL은 아직 해석되지 않았다. */
	public record RediscoverySnapshot(Instant queriedAt, List<RediscoveryCardRow> rows,
			Map<Long, List<TagResponse>> tagsByCardId) {
	}
}
