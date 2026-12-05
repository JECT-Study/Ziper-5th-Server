package com.ject.ziper.domain.auth.service;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import com.ject.ziper.domain.auth.repository.EmailLoginFailureRepository;

/**
 * 잠금이 끝났거나 30분 넘게 갱신되지 않은 로그인 실패 기록을 정리한다. 삭제는 {@code FOR UPDATE SKIP LOCKED}
 * 배치로 수행하므로 여러 인스턴스가 동시에 실행해도 같은 행을 두고 대기하지 않는다.
 */
@Component
public class EmailLoginFailureCleaner {
	static final int BATCH_SIZE = EmailLoginFailureRepository.DELETE_BATCH_SIZE;
	private static final Duration RETENTION = Duration.ofMinutes(30);

	private final EmailLoginFailureRepository loginFailures;
	private final Clock clock;

	@Autowired
	public EmailLoginFailureCleaner(EmailLoginFailureRepository loginFailures) {
		this(loginFailures, Clock.systemUTC());
	}

	EmailLoginFailureCleaner(EmailLoginFailureRepository loginFailures, Clock clock) {
		this.loginFailures = loginFailures;
		this.clock = clock;
	}

	@Scheduled(fixedDelay = 60000, initialDelay = 60000)
	public void deleteExpiredFailures() {
		Instant now = clock.instant();
		Instant cutoff = now.minus(RETENTION);
		int deleted;
		do {
			deleted = loginFailures.deleteExpired(cutoff, now);
		} while (deleted >= BATCH_SIZE);
	}
}
