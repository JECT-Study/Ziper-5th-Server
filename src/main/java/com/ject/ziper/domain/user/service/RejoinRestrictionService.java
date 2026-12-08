package com.ject.ziper.domain.user.service;

import java.time.Clock;
import java.util.ArrayList;
import java.util.List;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import com.ject.ziper.domain.user.repository.WithdrawalRepository;
import com.ject.ziper.global.error.BusinessException;
import com.ject.ziper.global.error.ErrorCode;
import com.ject.ziper.global.security.WithdrawnIdentityHasher;
import com.ject.ziper.global.security.oauth.OAuthProvider;

/** 탈퇴 후 24시간 동안 같은 이메일 또는 같은 소셜 계정의 신규 가입을 막는다(ADR 0025). */
@Service
public class RejoinRestrictionService {
	private final WithdrawalRepository repository;
	private final WithdrawnIdentityHasher hasher;
	private final Clock clock;

	@Autowired
	public RejoinRestrictionService(WithdrawalRepository repository, WithdrawnIdentityHasher hasher) {
		this(repository, hasher, Clock.systemUTC());
	}

	public RejoinRestrictionService(WithdrawalRepository repository, WithdrawnIdentityHasher hasher, Clock clock) {
		this.repository = repository;
		this.hasher = hasher;
		this.clock = clock;
	}

	/** 이메일 가입 경로에서 호출한다. */
	public void checkEmail(String email) {
		check(email, null, null);
	}

	/** 소셜 신규 가입 경로에서 소셜 식별자와 (제공된 경우) 이메일을 함께 검사한다. */
	public void checkOAuth(OAuthProvider provider, String providerId, String email) {
		check(email, provider, providerId);
	}

	private void check(String email, OAuthProvider provider, String providerId) {
		List<String> hashes = new ArrayList<>(2);
		if (email != null && !email.isBlank()) {
			hashes.add(hasher.email(email));
		}
		if (provider != null && providerId != null) {
			hashes.add(hasher.oauth(provider, providerId));
		}
		if (repository.isRestricted(hashes, clock.instant())) {
			throw new BusinessException(ErrorCode.REJOIN_RESTRICTED);
		}
	}
}
