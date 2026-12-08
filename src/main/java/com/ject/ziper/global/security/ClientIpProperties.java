package com.ject.ziper.global.security;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.regex.Pattern;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * 프록시가 전달한 클라이언트 IP 헤더를 신뢰할지 정하는 설정. 기본값은 헤더를 읽지 않는다(Fail-Closed).
 */
@ConfigurationProperties("app.security.client-ip")
public record ClientIpProperties(boolean trustCfConnectingIp, List<String> trustedProxyCidrs, String headerName,
		String proxySecretHeader, String proxySecret) {
	public static final String DEFAULT_HEADER_NAME = "CF-Connecting-IP";
	public static final String DEFAULT_PROXY_SECRET_HEADER = "X-Ziper-Edge-Secret";
	private static final int MIN_SECRET_BYTES = 32;
	private static final Pattern HEADER_NAME = Pattern.compile("[A-Za-z0-9-]+");

	public ClientIpProperties {
		if (trustedProxyCidrs != null && trustedProxyCidrs.stream().anyMatch(cidr -> cidr == null)) {
			throw new IllegalArgumentException("app.security.client-ip.trusted-proxy-cidrs must not contain null");
		}
		trustedProxyCidrs = trustedProxyCidrs == null
				? List.of()
				: trustedProxyCidrs.stream().map(String::trim).filter(cidr -> !cidr.isEmpty()).toList();
		trustedProxyCidrs.forEach(ClientIpResolver::validateCidr);
		headerName = headerName == null || headerName.isBlank() ? DEFAULT_HEADER_NAME : headerName.trim();
		proxySecretHeader = proxySecretHeader == null || proxySecretHeader.isBlank()
				? DEFAULT_PROXY_SECRET_HEADER
				: proxySecretHeader.trim();
		if (!HEADER_NAME.matcher(headerName).matches() || !HEADER_NAME.matcher(proxySecretHeader).matches()) {
			throw new IllegalArgumentException("app.security.client-ip header names must be valid HTTP header names");
		}
		proxySecret = proxySecret == null ? "" : proxySecret.trim();
		if (!proxySecret.isEmpty() && proxySecret.getBytes(StandardCharsets.UTF_8).length < MIN_SECRET_BYTES) {
			throw new IllegalArgumentException("app.security.client-ip.proxy-secret must be at least 32 bytes");
		}
		if (trustCfConnectingIp) {
			if (trustedProxyCidrs.isEmpty()) {
				throw new IllegalArgumentException(
						"app.security.client-ip.trusted-proxy-cidrs is required when trust-cf-connecting-ip is enabled");
			}
			if (!DEFAULT_HEADER_NAME.equalsIgnoreCase(headerName) && proxySecret.isEmpty()) {
				throw new IllegalArgumentException(
						"app.security.client-ip.proxy-secret is required when using a custom client IP header");
			}
		}
	}

	public boolean hasProxySecret() {
		return !proxySecret.isEmpty();
	}

	@Override
	public String toString() {
		return "ClientIpProperties[trustCfConnectingIp=" + trustCfConnectingIp + ", trustedProxyCidrs="
				+ trustedProxyCidrs + ", headerName=" + headerName + ", proxySecretHeader=" + proxySecretHeader
				+ ", proxySecret=" + (proxySecret.isEmpty() ? "[EMPTY]" : "[REDACTED]") + "]";
	}
}
