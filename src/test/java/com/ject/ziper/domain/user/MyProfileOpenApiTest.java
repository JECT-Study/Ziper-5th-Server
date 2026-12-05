package com.ject.ziper.domain.user;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.nio.charset.StandardCharsets;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.ject.ziper.global.persistence.PostgresTestSupport;

@SpringBootTest(properties = {"springdoc.api-docs.enabled=true", "springdoc.swagger-ui.enabled=true",
		"app.runtime-mode=local", "app.security.jwt-secret-base64=MDEyMzQ1Njc4OTAxMjM0NTY3ODkwMTIzNDU2Nzg5MDE="})
@ActiveProfiles("local")
@AutoConfigureMockMvc
class MyProfileOpenApiTest extends PostgresTestSupport {
	@Autowired
	private MockMvc mvc;

	@Autowired
	private ObjectMapper mapper;

	@Test
	void 로컬문서활성화상태에서_마이페이지스펙을조회하면_내정보조회와닉네임변경이한글문서와JWT인증으로노출된다() throws Exception {
		String body = mvc.perform(get("/v3/api-docs")).andExpect(status().isOk()).andReturn().getResponse()
				.getContentAsString(StandardCharsets.UTF_8);
		JsonNode root = mapper.readTree(body);

		JsonNode meOp = root.path("paths").path("/api/v1/users/me").path("get");
		assertThat(meOp.path("summary").asText()).contains("내 정보 조회");
		assertThat(meOp.path("tags").toString()).contains("마이페이지");
		assertThat(meOp.has("security")).isFalse();
		assertThat(meOp.path("parameters").isMissingNode() || meOp.path("parameters").isEmpty()).isTrue();

		JsonNode nicknameOp = root.path("paths").path("/api/v1/users/me/nickname").path("patch");
		assertThat(nicknameOp.path("summary").asText()).contains("닉네임 변경");
		assertThat(nicknameOp.path("description").asText()).contains("DUPLICATE_NICKNAME");

		JsonNode schemas = root.path("components").path("schemas");
		assertThat(schemas.path("MyProfileResponse").path("properties").has("authProvider")).isTrue();
		assertThat(schemas.path("MyProfileResponse").path("properties").has("agreements")).isTrue();
		assertThat(schemas.has("UpdateNicknameRequest")).isTrue();
		assertThat(schemas.has("UpdateNicknameResponse")).isTrue();
		assertThat(root.path("security").toString()).contains("bearerJWT");
	}
}
