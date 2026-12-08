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
class UserPasswordOpenApiTest extends PostgresTestSupport {
	@Autowired
	private MockMvc mvc;

	@Autowired
	private ObjectMapper mapper;

	@Test
	void 로컬문서활성화상태에서_비밀번호변경경로를조회하면_인증필요와한국어명세가포함된다() throws Exception {
		String body = mvc.perform(get("/v3/api-docs")).andExpect(status().isOk()).andReturn().getResponse()
				.getContentAsString(StandardCharsets.UTF_8);
		JsonNode root = mapper.readTree(body);
		JsonNode changePasswordOp = root.path("paths").path("/api/v1/users/me/password").path("patch");

		assertThat(changePasswordOp.isMissingNode()).isFalse();
		assertThat(changePasswordOp.path("summary").asText()).isEqualTo("비밀번호 변경");
		assertThat(changePasswordOp.path("description").asText()).contains("이메일 가입 계정");
		assertThat(changePasswordOp.path("tags").toString()).contains("회원");
		assertThat(changePasswordOp.has("security")).isFalse();

		JsonNode requestSchema = root.path("components").path("schemas").path("ChangePasswordRequest");
		assertThat(requestSchema.isMissingNode()).isFalse();
		assertThat(requestSchema.path("properties").has("currentPassword")).isTrue();
		assertThat(requestSchema.path("properties").has("newPassword")).isTrue();
		assertThat(requestSchema.path("required").toString()).contains("currentPassword", "newPassword");
	}
}
