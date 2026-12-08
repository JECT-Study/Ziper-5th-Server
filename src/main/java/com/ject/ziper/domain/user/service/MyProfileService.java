package com.ject.ziper.domain.user.service;

import java.util.Locale;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.ject.ziper.domain.user.dto.MyProfileResponse;
import com.ject.ziper.domain.user.dto.MyProfileResponse.Agreements;
import com.ject.ziper.domain.user.dto.MyProfileResponse.AuthProvider;
import com.ject.ziper.domain.user.dto.UpdateNicknameResponse;
import com.ject.ziper.domain.user.entity.User;
import com.ject.ziper.domain.user.entity.UserStatus;
import com.ject.ziper.domain.user.repository.OAuthUserRepository;
import com.ject.ziper.domain.user.repository.UserRepository;
import com.ject.ziper.global.error.BusinessException;
import com.ject.ziper.global.error.ErrorCode;
import com.ject.ziper.global.persistence.AdvisoryLockRepository;

@Service
public class MyProfileService {
	private static final String NICKNAME_LOCK_PREFIX = "nickname:";

	private final UserRepository users;
	private final OAuthUserRepository oauthUsers;
	private final AdvisoryLockRepository locks;

	public MyProfileService(UserRepository users, OAuthUserRepository oauthUsers, AdvisoryLockRepository locks) {
		this.users = users;
		this.oauthUsers = oauthUsers;
		this.locks = locks;
	}

	@Transactional(readOnly = true)
	public MyProfileResponse getMyProfile(Long userId) {
		User user = loadActiveUser(userId);
		Agreements agreements = new Agreements(user.getTermsAgreedAt() != null, user.getPrivacyAgreedAt() != null,
				user.isMarketingAgreed(), user.getTermsAgreedAt(), user.getPrivacyAgreedAt(),
				user.isMarketingAgreed() ? user.getMarketingAgreedAt() : null);
		return new MyProfileResponse(user.getId(), user.getNickname(), user.getEmail(), resolveAuthProvider(user),
				user.getPasswordHash() != null, agreements);
	}

	/**
	 * 이메일 가입과 같은 {@code nickname:} advisory lock으로 같은 닉네임을 요청한 변경·가입을 직렬화한 뒤 중복을
	 * 확인한다. 현재 닉네임과 같으면 잠금 없이 그대로 성공한다.
	 */
	@Transactional
	public UpdateNicknameResponse changeNickname(Long userId, String nickname) {
		NicknameService.validateFormat(nickname);
		User user = loadActiveUser(userId);
		if (nickname.equals(user.getNickname())) {
			return new UpdateNicknameResponse(nickname);
		}
		locks.lock(NICKNAME_LOCK_PREFIX + nickname.toLowerCase(Locale.ROOT));
		if (users.existsByNickname(nickname)) {
			throw new BusinessException(ErrorCode.DUPLICATE_NICKNAME);
		}
		user.changeNickname(nickname);
		users.saveAndFlush(user);
		return new UpdateNicknameResponse(nickname);
	}

	private User loadActiveUser(Long userId) {
		if (userId == null || userId <= 0L) {
			throw new BusinessException(ErrorCode.UNAUTHORIZED);
		}
		return users.findById(userId).filter(user -> user.getStatus() == UserStatus.ACTIVE)
				.orElseThrow(() -> new BusinessException(ErrorCode.UNAUTHORIZED));
	}

	private AuthProvider resolveAuthProvider(User user) {
		if (user.getOauthConnectId() == null) {
			return AuthProvider.EMAIL;
		}
		return oauthUsers.findById(user.getOauthConnectId())
				.map(oauthUser -> AuthProvider.valueOf(oauthUser.getProvider().name()))
				.orElseThrow(() -> new IllegalStateException("OAuth connection missing for user"));
	}
}
