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
class RediscoveryReportOpenApiTest extends PostgresTestSupport {
	@Autowired
	private MockMvc mvc;

	@Autowired
	private ObjectMapper mapper;

	@Test
	void 로컬문서활성화상태에서_리포트스펙을조회하면_한글문서와요청응답스키마와JWT인증으로노출된다() throws Exception {
		String body = mvc.perform(get("/v3/api-docs")).andExpect(status().isOk()).andReturn().getResponse()
				.getContentAsString(StandardCharsets.UTF_8);
		JsonNode root = mapper.readTree(body);

		JsonNode reportOp = root.path("paths").path("/api/v1/rediscovery/report").path("post");
		assertThat(reportOp.isMissingNode()).isFalse();
		assertThat(reportOp.path("summary").asText()).contains("재발견 세션 완료 리포트 집계");
		assertThat(reportOp.path("description").asText()).contains("정리한 위시 금액");
		assertThat(reportOp.path("tags").toString()).contains("재발견");
		assertThat(reportOp.has("security")).isFalse();

		JsonNode response = root.path("components").path("schemas").path("RediscoveryReportResponse")
				.path("properties");
		assertThat(response.has("totalProcessedCount")).isTrue();
		assertThat(response.has("keepCount")).isTrue();
		assertThat(response.has("purchaseCount")).isTrue();
		assertThat(response.has("deleteCount")).isTrue();
		assertThat(response.has("deleteTotalPrice")).isTrue();
		assertThat(response.has("keepTotalPrice")).isFalse();
		assertThat(root.path("components").path("schemas").has("RediscoveryReportRequest")).isTrue();

		assertThat(root.path("security").toString()).contains("bearerJWT");
	}
}
