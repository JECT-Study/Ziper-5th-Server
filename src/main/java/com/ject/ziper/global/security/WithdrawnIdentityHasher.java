package com.ject.ziper.global.security;

import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.util.Base64;
import java.util.HexFormat;
import java.util.Locale;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

import org.springframework.stereotype.Component;

import com.ject.ziper.global.security.oauth.OAuthProvider;

/**
 * 탈퇴 후 재가입 제한에 쓰는 이메일·소셜 식별자를 원문 없이 HMAC-SHA256으로 해시한다. 새 운영 비밀을 추가하지 않도록 JWT
 * 서명 비밀에서 용도 문자열로 별도 키를 파생한다(ADR 0025).
 */
@Component
public class WithdrawnIdentityHasher {
	private static final String ALGORITHM = "HmacSHA256";
	private static final byte[] PURPOSE = "withdrawn-identity-v1".getBytes(StandardCharsets.UTF_8);

	private final SecretKeySpec key;

	public WithdrawnIdentityHasher(SecurityProperties security) {
		byte[] jwtSecret = Base64.getDecoder().decode(security.jwtSecretBase64());
		this.key = new SecretKeySpec(mac(new SecretKeySpec(jwtSecret, ALGORITHM), PURPOSE), ALGORITHM);
	}

	public String email(String email) {
		return hash("email:" + email.toLowerCase(Locale.ROOT));
	}

	public String oauth(OAuthProvider provider, String providerId) {
		return hash("oauth:" + provider.name() + ":" + providerId);
	}

	private String hash(String value) {
		return HexFormat.of().formatHex(mac(key, value.getBytes(StandardCharsets.UTF_8)));
	}

	private static byte[] mac(SecretKeySpec secret, byte[] value) {
		try {
			Mac mac = Mac.getInstance(ALGORITHM);
			mac.init(secret);
			return mac.doFinal(value);
		} catch (GeneralSecurityException exception) {
			throw new IllegalStateException("Withdrawn identity HMAC is unavailable", exception);
		}
	}
}
