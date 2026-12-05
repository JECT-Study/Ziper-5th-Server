package com.ject.ziper.global.security;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;

import java.util.List;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.mock.web.MockHttpServletRequest;

class ClientIpResolverTest {
	private static final String SECRET = "0123456789abcdef0123456789abcdef";
	private static final List<String> TRUSTED = List.of("127.0.0.0/8", "::1/128", "172.16.0.0/12", "169.254.0.0/16");

	private static ClientIpResolver resolver(boolean trust, String headerName, String secret) {
		return new ClientIpResolver(new ClientIpProperties(trust, TRUSTED, headerName, null, secret));
	}

	private static MockHttpServletRequest request(String remote, String header, String value) {
		MockHttpServletRequest request = new MockHttpServletRequest();
		request.setRemoteAddr(remote);
		if (header != null) {
			request.addHeader(header, value);
		}
		return request;
	}

	@Test
	void 기본설정에서_신뢰프록시가헤더를보내면_헤더를무시하고직전홉을사용한다() {
		var resolver = new ClientIpResolver(new ClientIpProperties(false, null, null, null, null));
		assertThat(resolver.resolve(request("127.0.0.1", "CF-Connecting-IP", "203.0.113.5"))).isEqualTo("127.0.0.1");
	}

	@Test
	void 신뢰하지않는직전홉이헤더를보냈을때_해석하면_헤더를무시한다() {
		assertThat(resolver(true, null, null).resolve(request("198.51.100.10", "CF-Connecting-IP", "203.0.113.5")))
				.isEqualTo("198.51.100.10");
	}

	@Test
	void 신뢰프록시가IPv4와IPv6헤더를보냈을때_해석하면_클라이언트주소를사용한다() {
		var resolver = resolver(true, null, null);
		assertThat(resolver.resolve(request("172.18.0.2", "CF-Connecting-IP", "203.0.113.5"))).isEqualTo("203.0.113.5");
		assertThat(resolver.resolve(request("::1", "CF-Connecting-IP", "2001:db8:0:1:abcd:ef01:2345:6789")))
				.isEqualTo("2001:db8:0:1::/64");
		assertThat(resolver.resolve(request("169.254.8.1", "CF-Connecting-IP", "::1"))).isEqualTo("::1");
	}

	@Test
	void 헤더가중복되었을때_해석하면_직전홉으로되돌린다() {
		MockHttpServletRequest request = request("172.18.0.2", "CF-Connecting-IP", "203.0.113.5");
		request.addHeader("CF-Connecting-IP", "203.0.113.6");
		assertThat(resolver(true, null, null).resolve(request)).isEqualTo("172.18.0.2");
	}

	@ParameterizedTest
	@ValueSource(strings = {"1.1.1.1, 2.2.2.2", "1.1.1.1:8080", "010.0.0.1", "evil.example.com", " 1.1.1.1 ",
			"1.1.1.1\r\n", "0.0.0.0", "::", "224.0.0.1", "ff02::1", "[2001:db8::1]", "fe80::1%eth0", "1.1.1",
			"256.1.1.1", "1::2::3", ":1:2:3:4:5:6:7", "12345::1", ""})
	void 위조되거나잘못된헤더값이주어졌을때_해석하면_직전홉으로되돌린다(String value) {
		assertThat(resolver(true, null, null).resolve(request("172.18.0.2", "CF-Connecting-IP", value)))
				.isEqualTo("172.18.0.2");
	}

	@Test
	void XForwardedFor만있을때_해석하면_무시한다() {
		assertThat(resolver(true, null, null).resolve(request("172.18.0.2", "X-Forwarded-For", "203.0.113.5")))
				.isEqualTo("172.18.0.2");
	}

	@Test
	void IPv4매핑IPv6주소가주어졌을때_해석하면_IPv4와같게정규화한다() {
		var resolver = resolver(true, null, null);
		assertThat(resolver.resolve(request("172.18.0.2", "CF-Connecting-IP", "::ffff:203.0.113.5")))
				.isEqualTo("203.0.113.5");
		assertThat(resolver.resolve(request("172.18.0.2", "CF-Connecting-IP", "::ffff:cb00:7105")))
				.isEqualTo("203.0.113.5");
		assertThat(resolver.resolve(request("::ffff:172.18.0.2", "CF-Connecting-IP", "203.0.113.5")))
				.isEqualTo("203.0.113.5");
	}

	@Test
	void 표기가다른같은IPv6대역이주어졌을때_해석하면_같은64비트버킷을사용한다() {
		var resolver = resolver(true, null, null);
		assertThat(resolver.resolve(request("172.18.0.2", "CF-Connecting-IP", "2001:0db8:0000:0001::1")))
				.isEqualTo("2001:db8:0:1::/64");
		assertThat(resolver.resolve(request("172.18.0.2", "CF-Connecting-IP", "2001:db8:0:1:abcd:ef01:2345:6789")))
				.isEqualTo("2001:db8:0:1::/64");
	}

	@Test
	void 공유비밀이설정되었을때_일치하지않으면_헤더를무시한다() {
		var resolver = resolver(true, null, SECRET);
		MockHttpServletRequest valid = request("172.18.0.2", "CF-Connecting-IP", "203.0.113.5");
		valid.addHeader("X-Ziper-Edge-Secret", SECRET);
		assertThat(resolver.resolve(valid)).isEqualTo("203.0.113.5");

		assertThat(resolver.resolve(request("172.18.0.2", "CF-Connecting-IP", "203.0.113.5"))).isEqualTo("172.18.0.2");
		MockHttpServletRequest wrong = request("172.18.0.2", "CF-Connecting-IP", "203.0.113.5");
		wrong.addHeader("X-Ziper-Edge-Secret", SECRET + "x");
		assertThat(resolver.resolve(wrong)).isEqualTo("172.18.0.2");
		MockHttpServletRequest duplicated = request("172.18.0.2", "CF-Connecting-IP", "203.0.113.5");
		duplicated.addHeader("X-Ziper-Edge-Secret", SECRET);
		duplicated.addHeader("X-Ziper-Edge-Secret", SECRET);
		assertThat(resolver.resolve(duplicated)).isEqualTo("172.18.0.2");
	}

	@Test
	void 커스텀헤더가주어졌을때_공유비밀이있으면_해당헤더를사용한다() {
		var resolver = resolver(true, "X-Ziper-Client-IP", SECRET);
		MockHttpServletRequest request = request("172.18.0.2", "X-Ziper-Client-IP", "203.0.113.9");
		request.addHeader("X-Ziper-Edge-Secret", SECRET);
		assertThat(resolver.resolve(request)).isEqualTo("203.0.113.9");
	}

	@Test
	void 잘못된신뢰설정이주어졌을때_속성을만들면_부팅을거부한다() {
		assertThatIllegalArgumentException()
				.isThrownBy(() -> new ClientIpProperties(true, List.of(), null, null, null));
		assertThatIllegalArgumentException()
				.isThrownBy(() -> new ClientIpProperties(true, List.of("not-a-cidr"), null, null, null));
		assertThatIllegalArgumentException()
				.isThrownBy(() -> new ClientIpProperties(true, List.of("0.0.0.0/0"), null, null, null));
		assertThatIllegalArgumentException()
				.isThrownBy(() -> new ClientIpProperties(true, List.of("::/0"), null, null, null));
		assertThatIllegalArgumentException()
				.isThrownBy(() -> new ClientIpProperties(true, List.of("10.0.0.0/33"), null, null, null));
		assertThatIllegalArgumentException()
				.isThrownBy(() -> new ClientIpProperties(true, TRUSTED, null, null, "short"));
		assertThatIllegalArgumentException()
				.isThrownBy(() -> new ClientIpProperties(true, TRUSTED, "Bad Header", null, null));
		assertThatIllegalArgumentException()
				.isThrownBy(() -> new ClientIpProperties(true, TRUSTED, "X-Ziper-Client-IP", null, null));
	}

	@Test
	void 공유비밀이있는속성_문자열로변환하면_비밀값을마스킹한다() {
		var properties = new ClientIpProperties(true, TRUSTED, null, null, SECRET);
		assertThat(properties.toString()).doesNotContain(SECRET).contains("proxySecret=[REDACTED]");
		assertThat(new ClientIpProperties(false, null, null, null, null).toString()).contains("proxySecret=[EMPTY]");
	}
}
