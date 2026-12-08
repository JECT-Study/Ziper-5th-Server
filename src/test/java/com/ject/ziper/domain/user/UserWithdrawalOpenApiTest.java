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
class UserWithdrawalOpenApiTest extends PostgresTestSupport {
	@Autowired
	private MockMvc mvc;

	@Autowired
	private ObjectMapper mapper;

	@Test
	void 로컬문서활성화상태에서_회원탈퇴스펙을조회하면_한글문서와사유스키마와JWT인증으로노출된다() throws Exception {
		String body = mvc.perform(get("/v3/api-docs")).andExpect(status().isOk()).andReturn().getResponse()
				.getContentAsString(StandardCharsets.UTF_8);
		JsonNode root = mapper.readTree(body);

		JsonNode withdrawOp = root.path("paths").path("/api/v1/users/me").path("delete");
		assertThat(withdrawOp.path("summary").asText()).contains("회원 탈퇴");
		assertThat(withdrawOp.path("description").asText()).contains("REJOIN_RESTRICTED");
		assertThat(withdrawOp.path("tags").toString()).contains("회원");
		assertThat(withdrawOp.has("security")).isFalse();
		assertThat(withdrawOp.path("responses").has("204")).isTrue();

		JsonNode request = root.path("components").path("schemas").path("WithdrawUserRequest").path("properties");
		assertThat(request.path("reason").path("enum").toString()).contains("RARELY_USED", "HARD_TO_USE",
				"INCONVENIENT_SAVING", "OTHER");
		assertThat(request.has("reasonDetail")).isTrue();
		assertThat(root.path("security").toString()).contains("bearerJWT");
	}
}
