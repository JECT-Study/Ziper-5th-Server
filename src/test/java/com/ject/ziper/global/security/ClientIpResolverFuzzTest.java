package com.ject.ziper.global.security;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;

import java.net.Inet4Address;
import java.net.Inet6Address;
import java.net.InetAddress;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Random;

import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;

class ClientIpResolverFuzzTest {
	private static final long SEED = 0x5EED9401L;
	private static final String SECRET = "0123456789abcdef0123456789abcdef";
	private static final List<String> TRUSTED = List.of("127.0.0.0/8", "::1/128", "172.16.0.0/12", "169.254.0.0/16");

	@Test
	void 무작위변이헤더와원격주소가주어졌을때_퍼징해석하면_예외없이안전한버킷만반환한다() {
		Random random = new Random(SEED);
		ClientIpResolver resolver = new ClientIpResolver(new ClientIpProperties(true, TRUSTED, null, null, SECRET));
		String[] seeds = {"203.0.113.5", "0.0.0.0", "255.255.255.255", "224.0.0.1", "239.255.255.255", "::1", "::",
				"2001:db8::1", "ff02::1", "::ffff:203.0.113.5", "::ffff:0.0.0.0", "::ffff:224.0.0.1",
				"64:ff9b::192.0.2.1", "1:2:3:4:5:6:192.0.2.1", "1:2:3:4:5:6::192.0.2.1", "010.0.0.1", "1.1.1.1:80",
				"1.1.1.1, 2.2.2.2", "[2001:db8::1]", "fe80::1%eth0", ":::1", "1:::", "1::2::3", "evil.example.com", "",
				" ".repeat(45), "a".repeat(46), "1".repeat(200)};

		for (int i = 0; i < 5000; i++) {
			String header = i < seeds.length ? seeds[i] : mutate(seeds[random.nextInt(seeds.length)], random);
			String remote = switch (i % 7) {
				case 0 -> "172.18.0.2";
				case 1 -> "::ffff:172.18.0.2";
				case 2 -> "::1";
				case 3 -> "198.51.100.9";
				case 4 -> mutate("2001:db8::1", random);
				case 5 -> "";
				default -> null;
			};
			MockHttpServletRequest request = new MockHttpServletRequest();
			request.setRemoteAddr(remote);
			if (random.nextBoolean()) {
				request.addHeader("X-Ziper-Edge-Secret", random.nextInt(4) == 0 ? mutate(SECRET, random) : SECRET);
			}
			if (header != null) {
				request.addHeader("CF-Connecting-IP", header);
				if (random.nextInt(10) == 0) {
					request.addHeader("CF-Connecting-IP", "203.0.113.99");
				}
			}

			String resolved = resolver.resolve(request);
			assertThat(resolved).isNotNull().isNotBlank();
			if (ClientIpResolver.parseIpLiteral(remote) == null) {
				assertThat(resolved).isEqualTo("unknown");
			}
			assertThat(resolved).isNotIn("0.0.0.0", "::", "::/0");
			assertThat(resolved).doesNotContainAnyWhitespaces();
		}
	}

	@Test
	void 다양한IPv4와IPv6표기변형이주어졌을때_InetAddress와차분비교하면_바이트와버킷이일치한다() throws Exception {
		Random random = new Random(SEED + 1);
		ClientIpResolver resolver = new ClientIpResolver(new ClientIpProperties(true, TRUSTED, null, null, null));

		for (int i = 0; i < 1000; i++) {
			byte[] ipv4 = new byte[4];
			random.nextBytes(ipv4);
			if ((ipv4[0] & 0xf0) == 0xe0 || (ipv4[0] == 0 && ipv4[1] == 0 && ipv4[2] == 0 && ipv4[3] == 0)) {
				ipv4[0] = (byte) 203;
			}
			String dotted = formatIpv4(ipv4);
			String mappedDotted = "::ffff:" + dotted;
			String mappedUpper = "0000:0000:0000:0000:0000:FFFF:" + dotted;
			String mappedHex = String.format(Locale.ROOT, "::ffff:%04x:%04x",
					((ipv4[0] & 0xff) << 8) | (ipv4[1] & 0xff), ((ipv4[2] & 0xff) << 8) | (ipv4[3] & 0xff));

			assertThat(ClientIpResolver.parseIpLiteral(dotted)).containsExactly(ipv4);
			assertThat(ClientIpResolver.parseIpLiteral(mappedDotted)).containsExactly(ipv4);
			assertThat(ClientIpResolver.parseIpLiteral(mappedUpper)).containsExactly(ipv4);
			assertThat(ClientIpResolver.parseIpLiteral(mappedHex)).containsExactly(ipv4);
			assertThat(InetAddress.getByName(dotted)).isInstanceOf(Inet4Address.class);
			assertThat(InetAddress.getByName(dotted).getAddress()).containsExactly(ipv4);

			assertThat(resolveWithHeader(resolver, dotted)).isEqualTo(dotted);
			assertThat(resolveWithHeader(resolver, mappedDotted)).isEqualTo(dotted);
			assertThat(resolveWithHeader(resolver, mappedUpper)).isEqualTo(dotted);
			assertThat(resolveWithHeader(resolver, mappedHex)).isEqualTo(dotted);
		}

		for (int i = 0; i < 1000; i++) {
			byte[] ipv6 = new byte[16];
			random.nextBytes(ipv6);
			if ((ipv6[0] & 0xff) == 0xff) {
				ipv6[0] = 0x20;
			}
			if (ipv6[0] == 0 && ipv6[1] == 0 && ipv6[2] == 0 && ipv6[3] == 0 && ipv6[4] == 0 && ipv6[5] == 0
					&& ipv6[6] == 0 && ipv6[7] == 0) {
				ipv6[0] = 0x20;
				ipv6[1] = 0x01;
			}
			String fullUpper = formatFullIpv6(ipv6, true);
			String fullLower = formatFullIpv6(ipv6, false);
			String compressed = InetAddress.getByAddress(ipv6).getHostAddress();
			String mixedTrailingIpv4 = formatMixedIpv6(ipv6);

			byte[] parsedFull = ClientIpResolver.parseIpLiteral(fullUpper);
			byte[] parsedLower = ClientIpResolver.parseIpLiteral(fullLower);
			byte[] parsedCompressed = ClientIpResolver.parseIpLiteral(compressed);
			byte[] parsedMixed = ClientIpResolver.parseIpLiteral(mixedTrailingIpv4);

			assertThat(parsedFull).containsExactly(ipv6);
			assertThat(parsedLower).containsExactly(ipv6);
			assertThat(parsedCompressed).containsExactly(ipv6);
			assertThat(parsedMixed).containsExactly(ipv6);
			assertThat(InetAddress.getByName(fullLower)).isInstanceOf(Inet6Address.class);

			byte[] sibling = Arrays.copyOf(ipv6, 16);
			for (int j = 8; j < 16; j++) {
				sibling[j] = (byte) random.nextInt(256);
			}
			String expectedBucket = resolveWithHeader(resolver, fullUpper);
			assertThat(expectedBucket).endsWith("/64");
			assertThat(resolveWithHeader(resolver, fullLower)).isEqualTo(expectedBucket);
			assertThat(resolveWithHeader(resolver, compressed)).isEqualTo(expectedBucket);
			assertThat(resolveWithHeader(resolver, mixedTrailingIpv4)).isEqualTo(expectedBucket);
			assertThat(resolveWithHeader(resolver, formatFullIpv6(sibling, false))).isEqualTo(expectedBucket);
		}
	}

	@Test
	void IPv4와IPv6모든프리픽스비트경계가주어졌을때_신뢰CIDR을판정하면_정확한비트경계에서만일치한다() {
		Random random = new Random(SEED + 2);
		for (int prefix = 1; prefix <= 32; prefix++) {
			byte[] base = new byte[4];
			random.nextBytes(base);
			String cidr = formatIpv4(base) + "/" + prefix;
			ClientIpResolver resolver = new ClientIpResolver(
					new ClientIpProperties(true, List.of(cidr), null, null, null));

			byte[] flippedInside = Arrays.copyOf(base, 4);
			if (prefix < 32) {
				flipBit(flippedInside, prefix);
			}
			assertThat(resolve(resolver, formatIpv4(flippedInside), "203.0.113.5")).isEqualTo("203.0.113.5");

			byte[] flippedOutside = Arrays.copyOf(base, 4);
			flipBit(flippedOutside, prefix - 1);
			String outsideIp = formatIpv4(flippedOutside);
			assertThat(resolve(resolver, outsideIp, "203.0.113.5")).isEqualTo(outsideIp);
		}

		for (int prefix = 1; prefix <= 128; prefix++) {
			byte[] base = new byte[16];
			random.nextBytes(base);
			base[0] = 0x20;
			base[1] = 0x01;
			String cidr = formatFullIpv6(base, false) + "/" + prefix;
			ClientIpResolver resolver = new ClientIpResolver(
					new ClientIpProperties(true, List.of(cidr), null, null, null));

			byte[] flippedInside = Arrays.copyOf(base, 16);
			if (prefix < 128) {
				flipBit(flippedInside, prefix);
			}
			assertThat(resolve(resolver, formatFullIpv6(flippedInside, false), "203.0.113.5")).isEqualTo("203.0.113.5");

			byte[] flippedOutside = Arrays.copyOf(base, 16);
			flipBit(flippedOutside, prefix - 1);
			assertThat(resolve(resolver, formatFullIpv6(flippedOutside, false), "203.0.113.5")).endsWith("/64");
		}
	}

	@Test
	void IPv4임베디드와특수IPv6경계값이주어졌을때_해석하면_정책에맞게거부하거나정규화한다() {
		ClientIpResolver resolver = new ClientIpResolver(new ClientIpProperties(true, TRUSTED, null, null, null));

		assertThat(resolveWithHeader(resolver, "::ffff:0.0.0.0")).isEqualTo("172.18.0.2");
		assertThat(resolveWithHeader(resolver, "::ffff:224.0.0.1")).isEqualTo("172.18.0.2");
		assertThat(resolveWithHeader(resolver, "::ffff:239.255.255.255")).isEqualTo("172.18.0.2");
		assertThat(resolveWithHeader(resolver, "0:0:0:0:0:0:0:0")).isEqualTo("172.18.0.2");
		assertThat(resolveWithHeader(resolver, "0000:0000:0000:0000:0000:0000:0000:0001")).isEqualTo("::1");
		assertThat(resolveWithHeader(resolver, "::2")).isEqualTo("::/64");
		assertThat(resolveWithHeader(resolver, "64:ff9b::192.0.2.1")).isEqualTo("64:ff9b::/64");
		assertThat(resolveWithHeader(resolver, "1:2:3:4:5:6:192.0.2.1")).isEqualTo("1:2:3:4::/64");
		assertThat(resolveWithHeader(resolver, "1:2:3:4:5::192.0.2.1")).isEqualTo("1:2:3:4::/64");
		assertThat(resolveWithHeader(resolver, "1:2:3:4:5:6::192.0.2.1")).isEqualTo("172.18.0.2");
		assertThat(resolveWithHeader(resolver, "::ffff:0:192.0.2.1")).isEqualTo("::/64");
	}

	@Test
	void 잘못된CIDR과속성경계값이주어졌을때_설정을생성하면_부팅전검증으로차단한다() {
		List<String> invalidCidrs = List.of("0.0.0.0/0", "::/0", "10.0.0.0/-1", "10.0.0.0/33", "2001:db8::/129",
				"10.0.0.0/", "10.0.0.0/8/8", "10.0.0.0/08", "::ffff:172.16.0.0/108", "10.0.0.0/abc", "invalid");
		for (String invalidCidr : invalidCidrs) {
			assertThatIllegalArgumentException().as("CIDR must be rejected: %s", invalidCidr)
					.isThrownBy(() -> new ClientIpProperties(false, List.of(invalidCidr), null, null, null));
		}

		List<String> listWithNull = new ArrayList<>();
		listWithNull.add("127.0.0.1/32");
		listWithNull.add(null);
		assertThatIllegalArgumentException()
				.isThrownBy(() -> new ClientIpProperties(true, listWithNull, null, null, null));

		assertThatIllegalArgumentException()
				.isThrownBy(() -> new ClientIpProperties(false, null, null, null, "a".repeat(31)));
		assertThat(new ClientIpProperties(false, null, null, null, "a".repeat(32)).hasProxySecret()).isTrue();

		String thirtyByteKorean = "가".repeat(10);
		String thirtyThreeByteKorean = "가".repeat(11);
		assertThat(thirtyByteKorean.getBytes(StandardCharsets.UTF_8)).hasSize(30);
		assertThat(thirtyThreeByteKorean.getBytes(StandardCharsets.UTF_8)).hasSize(33);
		assertThatIllegalArgumentException()
				.isThrownBy(() -> new ClientIpProperties(false, null, null, null, thirtyByteKorean));
		assertThat(new ClientIpProperties(false, null, null, null, thirtyThreeByteKorean).hasProxySecret()).isTrue();

		assertThatIllegalArgumentException()
				.isThrownBy(() -> new ClientIpProperties(false, null, "X-Header\r\nEvil", null, null));
		assertThatIllegalArgumentException()
				.isThrownBy(() -> new ClientIpProperties(false, null, null, "X-Secret:bad", null));
		assertThat(new ClientIpProperties(true, TRUSTED, "cf-connecting-ip", null, null).headerName())
				.isEqualTo("cf-connecting-ip");
	}

	private static String resolveWithHeader(ClientIpResolver resolver, String headerValue) {
		return resolve(resolver, "172.18.0.2", headerValue);
	}

	private static String resolve(ClientIpResolver resolver, String remoteAddr, String headerValue) {
		MockHttpServletRequest request = new MockHttpServletRequest();
		request.setRemoteAddr(remoteAddr);
		request.addHeader("CF-Connecting-IP", headerValue);
		return resolver.resolve(request);
	}

	private static String formatIpv4(byte[] bytes) {
		return (bytes[0] & 0xff) + "." + (bytes[1] & 0xff) + "." + (bytes[2] & 0xff) + "." + (bytes[3] & 0xff);
	}

	private static String formatFullIpv6(byte[] bytes, boolean uppercase) {
		StringBuilder sb = new StringBuilder();
		String pattern = uppercase ? "%04X" : "%04x";
		for (int i = 0; i < 8; i++) {
			if (i > 0) {
				sb.append(':');
			}
			int group = ((bytes[i * 2] & 0xff) << 8) | (bytes[i * 2 + 1] & 0xff);
			sb.append(String.format(Locale.ROOT, pattern, group));
		}
		return sb.toString();
	}

	private static String formatMixedIpv6(byte[] bytes) {
		StringBuilder sb = new StringBuilder();
		for (int i = 0; i < 6; i++) {
			int group = ((bytes[i * 2] & 0xff) << 8) | (bytes[i * 2 + 1] & 0xff);
			sb.append(Integer.toHexString(group)).append(':');
		}
		sb.append(bytes[12] & 0xff).append('.').append(bytes[13] & 0xff).append('.').append(bytes[14] & 0xff)
				.append('.').append(bytes[15] & 0xff);
		return sb.toString();
	}

	private static void flipBit(byte[] bytes, int bitIndex) {
		int byteIndex = bitIndex / 8;
		int bitInByte = 7 - (bitIndex % 8);
		bytes[byteIndex] ^= (byte) (1 << bitInByte);
	}

	private static String mutate(String seed, Random random) {
		String alphabet = "0123456789abcdefABCDEF:.%/[], \t\r\n\0가İz";
		StringBuilder sb = new StringBuilder(seed);
		int ops = 1 + random.nextInt(4);
		for (int i = 0; i < ops; i++) {
			int op = random.nextInt(4);
			if (op == 0 && !sb.isEmpty()) {
				sb.deleteCharAt(random.nextInt(sb.length()));
			} else if (op == 1) {
				int pos = sb.isEmpty() ? 0 : random.nextInt(sb.length() + 1);
				sb.insert(pos, alphabet.charAt(random.nextInt(alphabet.length())));
			} else if (op == 2 && !sb.isEmpty()) {
				sb.setCharAt(random.nextInt(sb.length()), alphabet.charAt(random.nextInt(alphabet.length())));
			} else {
				sb.append(alphabet.charAt(random.nextInt(alphabet.length())));
			}
		}
		return sb.toString();
	}
}
