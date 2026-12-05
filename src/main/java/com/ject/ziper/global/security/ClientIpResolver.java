package com.ject.ziper.global.security;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import jakarta.servlet.http.HttpServletRequest;

/**
 * 요청의 클라이언트 IP를 판별해 제한 키로 쓸 정규화 문자열을 반환한다. 헤더는 다음 조건을 모두 통과할 때만 신뢰한다. 설정이 헤더
 * 신뢰를 켰고, 직전 홉이 신뢰 프록시 CIDR에 속하며, 공유 비밀이 설정돼 있으면 일치하고, 헤더가 정확히 하나이며 순수 IP
 * 리터럴이다. 어느 하나라도 어긋나면 직전 홉 주소로 되돌린다. DNS 조회와 {@code X-Forwarded-For}는 사용하지 않는다.
 */
public final class ClientIpResolver {
	private static final int MAX_IP_LENGTH = 45;
	private static final String UNKNOWN = "unknown";

	private final ClientIpProperties properties;
	private final List<Cidr> trustedProxies;
	private final byte[] expectedSecretDigest;

	public ClientIpResolver(ClientIpProperties properties) {
		this.properties = properties;
		this.trustedProxies = properties.trustedProxyCidrs().stream().map(ClientIpResolver::parseCidr).toList();
		this.expectedSecretDigest = properties.hasProxySecret() ? sha256(properties.proxySecret()) : null;
	}

	public String resolve(HttpServletRequest request) {
		byte[] remote = parseIpLiteral(request.getRemoteAddr());
		if (remote == null) {
			return UNKNOWN;
		}
		if (!properties.trustCfConnectingIp() || trustedProxies.stream().noneMatch(cidr -> cidr.matches(remote))) {
			return bucket(remote);
		}
		if (expectedSecretDigest != null) {
			String provided = singleHeader(request, properties.proxySecretHeader());
			if (provided == null || !MessageDigest.isEqual(expectedSecretDigest, sha256(provided))) {
				return bucket(remote);
			}
		}
		byte[] client = parseIpLiteral(singleHeader(request, properties.headerName()));
		if (client == null || isUnspecified(client) || isMulticast(client)) {
			return bucket(remote);
		}
		return bucket(client);
	}

	static void validateCidr(String cidr) {
		parseCidr(cidr);
	}

	private static Cidr parseCidr(String value) {
		int slash = value.indexOf('/');
		String literal = slash < 0 ? value : value.substring(0, slash);
		byte[] raw = parseRaw(literal);
		if (raw == null || unwrapMapped(raw) != raw) {
			throw new IllegalArgumentException("Invalid trusted proxy CIDR");
		}
		int max = raw.length * 8;
		int prefix = max;
		if (slash >= 0) {
			String digits = value.substring(slash + 1);
			if (digits.isEmpty() || digits.length() > 3 || digits.charAt(0) == '0'
					|| !digits.chars().allMatch(c -> c >= '0' && c <= '9')) {
				throw new IllegalArgumentException("Invalid trusted proxy CIDR prefix");
			}
			prefix = Integer.parseInt(digits);
		}
		if (prefix < 1 || prefix > max) {
			throw new IllegalArgumentException("Trusted proxy CIDR prefix must be between 1 and " + max);
		}
		return new Cidr(raw, prefix);
	}

	private static String singleHeader(HttpServletRequest request, String name) {
		var values = request.getHeaders(name);
		if (values == null) {
			return null;
		}
		List<String> collected = Collections.list(values);
		return collected.size() == 1 ? collected.getFirst() : null;
	}

	static byte[] parseIpLiteral(String value) {
		byte[] raw = parseRaw(value);
		return raw == null ? null : unwrapMapped(raw);
	}

	private static byte[] parseRaw(String value) {
		if (value == null || value.isEmpty() || value.length() > MAX_IP_LENGTH) {
			return null;
		}
		for (int i = 0; i < value.length(); i++) {
			char c = value.charAt(i);
			if (c <= 0x20 || c >= 0x7f) {
				return null;
			}
		}
		return value.indexOf(':') >= 0 ? parseIpv6(value) : parseIpv4(value);
	}

	private static byte[] parseIpv4(String value) {
		String[] parts = value.split("\\.", -1);
		if (parts.length != 4) {
			return null;
		}
		byte[] bytes = new byte[4];
		for (int i = 0; i < 4; i++) {
			String part = parts[i];
			if (part.isEmpty() || part.length() > 3 || (part.length() > 1 && part.charAt(0) == '0')
					|| !part.chars().allMatch(c -> c >= '0' && c <= '9')) {
				return null;
			}
			int number = Integer.parseInt(part);
			if (number > 255) {
				return null;
			}
			bytes[i] = (byte) number;
		}
		return bytes;
	}

	private static byte[] parseIpv6(String value) {
		int compression = value.indexOf("::");
		if (compression != value.lastIndexOf("::")) {
			return null;
		}
		List<Integer> head;
		List<Integer> tail = List.of();
		if (compression < 0) {
			head = parseGroups(value, true);
		} else {
			head = parseGroups(value.substring(0, compression), false);
			tail = parseGroups(value.substring(compression + 2), true);
		}
		if (head == null || tail == null) {
			return null;
		}
		int total = head.size() + tail.size();
		if (compression < 0 ? total != 8 : total > 7) {
			return null;
		}
		int[] groups = new int[8];
		for (int i = 0; i < head.size(); i++) {
			groups[i] = head.get(i);
		}
		for (int i = 0; i < tail.size(); i++) {
			groups[8 - tail.size() + i] = tail.get(i);
		}
		byte[] bytes = new byte[16];
		for (int i = 0; i < 8; i++) {
			bytes[i * 2] = (byte) (groups[i] >> 8);
			bytes[i * 2 + 1] = (byte) groups[i];
		}
		return bytes;
	}

	private static List<Integer> parseGroups(String text, boolean allowTrailingIpv4) {
		List<Integer> groups = new ArrayList<>();
		if (text.isEmpty()) {
			return groups;
		}
		String[] tokens = text.split(":", -1);
		for (int i = 0; i < tokens.length; i++) {
			String token = tokens[i];
			if (token.isEmpty()) {
				return null;
			}
			if (token.indexOf('.') >= 0) {
				byte[] ipv4 = i == tokens.length - 1 && allowTrailingIpv4 ? parseIpv4(token) : null;
				if (ipv4 == null) {
					return null;
				}
				groups.add(((ipv4[0] & 0xff) << 8) | (ipv4[1] & 0xff));
				groups.add(((ipv4[2] & 0xff) << 8) | (ipv4[3] & 0xff));
				continue;
			}
			if (token.length() > 4 || !token.chars().allMatch(c -> Character.digit(c, 16) >= 0)) {
				return null;
			}
			groups.add(Integer.parseInt(token, 16));
		}
		return groups;
	}

	private static byte[] unwrapMapped(byte[] raw) {
		if (raw.length != 16) {
			return raw;
		}
		for (int i = 0; i < 10; i++) {
			if (raw[i] != 0) {
				return raw;
			}
		}
		if (raw[10] != (byte) 0xff || raw[11] != (byte) 0xff) {
			return raw;
		}
		return new byte[]{raw[12], raw[13], raw[14], raw[15]};
	}

	private static boolean isUnspecified(byte[] address) {
		for (byte b : address) {
			if (b != 0) {
				return false;
			}
		}
		return true;
	}

	private static boolean isMulticast(byte[] address) {
		return address.length == 4 ? (address[0] & 0xf0) == 0xe0 : (address[0] & 0xff) == 0xff;
	}

	private static String bucket(byte[] address) {
		if (address.length == 4) {
			return (address[0] & 0xff) + "." + (address[1] & 0xff) + "." + (address[2] & 0xff) + "."
					+ (address[3] & 0xff);
		}
		boolean loopback = address[15] == 1;
		for (int i = 0; i < 15 && loopback; i++) {
			loopback = address[i] == 0;
		}
		if (loopback) {
			return "::1";
		}
		int[] groups = new int[8];
		for (int i = 0; i < 4; i++) {
			groups[i] = ((address[i * 2] & 0xff) << 8) | (address[i * 2 + 1] & 0xff);
		}
		return format(groups) + "/64";
	}

	private static String format(int[] groups) {
		int bestStart = -1;
		int bestLength = 0;
		for (int i = 0; i < 8;) {
			if (groups[i] != 0) {
				i++;
				continue;
			}
			int end = i;
			while (end < 8 && groups[end] == 0) {
				end++;
			}
			if (end - i > bestLength) {
				bestStart = i;
				bestLength = end - i;
			}
			i = end;
		}
		if (bestLength < 2) {
			bestStart = -1;
		}
		StringBuilder text = new StringBuilder();
		for (int i = 0; i < 8; i++) {
			if (i == bestStart) {
				text.append("::");
				i += bestLength - 1;
				continue;
			}
			if (!text.isEmpty() && text.charAt(text.length() - 1) != ':') {
				text.append(':');
			}
			text.append(Integer.toHexString(groups[i]));
		}
		return text.toString();
	}

	private static byte[] sha256(String value) {
		try {
			return MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8));
		} catch (NoSuchAlgorithmException exception) {
			throw new IllegalStateException("SHA-256 is unavailable", exception);
		}
	}

	private record Cidr(byte[] address, int prefix) {
		boolean matches(byte[] candidate) {
			if (candidate.length != address.length) {
				return false;
			}
			int full = prefix / 8;
			for (int i = 0; i < full; i++) {
				if (candidate[i] != address[i]) {
					return false;
				}
			}
			int remainder = prefix % 8;
			if (remainder == 0) {
				return true;
			}
			int mask = 0xff << (8 - remainder) & 0xff;
			return (candidate[full] & mask) == (address[full] & mask);
		}
	}
}
