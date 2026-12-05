package com.ject.ziper.domain.user.service;

import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.ject.ziper.domain.user.entity.User;
import com.ject.ziper.domain.user.entity.UserStatus;
import com.ject.ziper.domain.user.repository.UserRepository;
import com.ject.ziper.global.error.BusinessException;
import com.ject.ziper.global.error.ErrorCode;
import com.ject.ziper.global.persistence.AdvisoryLockRepository;
import com.ject.ziper.global.security.PasswordPolicy;

import io.sentry.spring.jakarta.tracing.SentrySpan;

@Service
public class UserPasswordService {
	private final UserRepository users;
	private final PasswordEncoder passwordEncoder;
	private final AdvisoryLockRepository locks;

	public UserPasswordService(UserRepository users, PasswordEncoder passwordEncoder, AdvisoryLockRepository locks) {
		this.users = users;
		this.passwordEncoder = passwordEncoder;
		this.locks = locks;
	}

	@Transactional
	@SentrySpan(operation = "service", description = "UserPasswordService.changePassword")
	public void changePassword(Long userId, String currentPassword, String newPassword) {
		locks.lock("user:" + userId);
		User user = users.findById(userId).orElseThrow(() -> new BusinessException(ErrorCode.UNAUTHORIZED));
		if (user.getStatus() != UserStatus.ACTIVE) {
			throw new BusinessException(ErrorCode.UNAUTHORIZED);
		}
		if (!user.hasPassword()) {
			throw new BusinessException(ErrorCode.PASSWORD_CHANGE_NOT_SUPPORTED);
		}
		if (!PasswordPolicy.isWithinBcryptLimit(currentPassword)
				|| !passwordEncoder.matches(currentPassword, user.getPasswordHash())) {
			throw new BusinessException(ErrorCode.CURRENT_PASSWORD_MISMATCH);
		}
		PasswordPolicy.validate(newPassword);
		if (currentPassword.equals(newPassword)) {
			throw new BusinessException(ErrorCode.SAME_AS_CURRENT_PASSWORD);
		}
		user.changePassword(passwordEncoder.encode(newPassword));
	}
}
