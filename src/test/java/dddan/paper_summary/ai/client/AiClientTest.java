package dddan.paper_summary.ai.client;

import dddan.paper_summary.ai.config.AiProperties;
import dddan.paper_summary.ai.dto.AiAnalyzeResponse;
import dddan.paper_summary.ai.dto.AiRequestDto;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

import java.io.IOException;
import java.time.Duration;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.*;

/**
 * AI 서버 응답 종류별로 AiClient가 결과를 돌려주거나 알맞은 코드의 AiClientException을 던지는지 확인한다.
 */
class AiClientTest {

	private static final String BASE_URL = "http://ai.internal:5000";

	private MockRestServiceServer server;
	private AiClient aiClient;

	private final AiRequestDto request = AiRequestDto.builder()
		.paperId("p-1")
		.paperTitle("title")
		.formulaPages(List.of())
		.sections(List.of())
		.build();

	@BeforeEach
	void setUp() {
		RestClient.Builder builder = RestClient.builder().baseUrl(BASE_URL);
		server = MockRestServiceServer.bindTo(builder).build();
		AiProperties properties = new AiProperties(BASE_URL, "/analyze", Duration.ofSeconds(1), Duration.ofSeconds(1));
		aiClient = new AiClient(builder.build(), properties);
	}

	@Test
	@DisplayName("정상 응답이면 결과를 반환한다")
	void success() {
		server.expect(requestTo(BASE_URL + "/analyze")).andExpect(method(org.springframework.http.HttpMethod.POST))
			.andRespond(withSuccess("""
                        {"paper_id":"p-1","title":"title","table_of_contents":"",
                         "formula_results":[],"section_image_results":[]}
                        """, MediaType.APPLICATION_JSON));

		AiAnalyzeResponse response = aiClient.sendSectionRequest(request);

		assertNotNull(response);
		server.verify();
	}

	@Test
	@DisplayName("5xx 응답이면 AI_ERROR_RESPONSE")
	void errorResponse() {
		server.expect(requestTo(BASE_URL + "/analyze"))
			.andRespond(withStatus(HttpStatus.INTERNAL_SERVER_ERROR).body("Traceback ..."));

		AiClientException e = assertThrows(AiClientException.class, () -> aiClient.sendSectionRequest(request));

		assertEquals("AI_ERROR_RESPONSE", e.getCode());
		assertFalse(e.getPublicMessage().contains("Traceback"));
	}

	@Test
	@DisplayName("JSON이 아닌 응답이면 AI_BAD_RESPONSE")
	void notJson() {
		server.expect(requestTo(BASE_URL + "/analyze"))
			.andRespond(withSuccess("<html>oops</html>", MediaType.TEXT_HTML));

		AiClientException e = assertThrows(AiClientException.class, () -> aiClient.sendSectionRequest(request));

		assertEquals("AI_BAD_RESPONSE", e.getCode());
	}

	@Test
	@DisplayName("연결 실패면 AI_UNAVAILABLE이고 응답 문구에 내부 주소가 없다")
	void unavailable() {
		server.expect(requestTo(BASE_URL + "/analyze"))
			.andRespond(withException(new IOException("Connection refused")));

		AiClientException e = assertThrows(AiClientException.class, () -> aiClient.sendSectionRequest(request));

		assertEquals("AI_UNAVAILABLE", e.getCode());
		assertFalse(e.getPublicMessage().contains("ai.internal"));
		assertTrue(e.getMessage().contains("ai.internal"));   // 상세 내용(로그용)에는 주소가 남음
	}
}