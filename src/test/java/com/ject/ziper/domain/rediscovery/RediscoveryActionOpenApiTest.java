package com.ject.ziper.domain.rediscovery;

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
class RediscoveryActionOpenApiTest extends PostgresTestSupport {
	@Autowired
	private MockMvc mvc;

	@Autowired
	private ObjectMapper mapper;

	@Test
	void 로컬문서활성화상태에서_재발견액션스펙을조회하면_클라이언트계약과같은경로와스키마로노출된다() throws Exception {
		String body = mvc.perform(get("/v3/api-docs")).andExpect(status().isOk()).andReturn().getResponse()
				.getContentAsString(StandardCharsets.UTF_8);
		JsonNode root = mapper.readTree(body);

		JsonNode op = root.path("paths").path("/api/v1/rediscovery/cards/{cardId}/actions").path("post");
		assertThat(op.path("summary").asText()).isEqualTo("재발견 스와이프 액션");
		assertThat(op.path("tags").toString()).contains("재발견");
		assertThat(op.has("security")).isFalse();

		JsonNode schemas = root.path("components").path("schemas");
		assertThat(schemas.path("RediscoveryActionRequest").path("properties").path("action").path("enum").toString())
				.contains("KEEP", "PURCHASE", "DELETE");
		JsonNode response = schemas.path("RediscoveryActionResponse").path("properties");
		assertThat(response.has("cardId")).isTrue();
		assertThat(response.has("action")).isTrue();
		assertThat(response.has("affectedBoardCount")).isTrue();
		assertThat(response.has("nextRediscoveryDays")).isTrue();
		assertThat(root.path("security").toString()).contains("bearerJWT");
	}
}
