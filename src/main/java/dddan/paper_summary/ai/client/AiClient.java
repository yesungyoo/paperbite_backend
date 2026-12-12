package dddan.paper_summary.ai.client;

import dddan.paper_summary.ai.config.AiProperties;
import dddan.paper_summary.ai.dto.AiAnalyzeResponse;
import dddan.paper_summary.ai.dto.AiFullTextRequest;
import dddan.paper_summary.ai.dto.AiRequestDto;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestClientResponseException;

/**
 * AI 서버와의 통신을 담당하는 Client 클래스
 * - 섹션/그림/수식 분석 요청을 AI 서버(POST /analyze)에 보내고 결과를 받는다.
 * - 연결 실패, 타임아웃, 4xx/5xx 응답, 읽을 수 없는 응답은 AiClientException으로 감싸서 던진다.
 * - 예외의 상세 내용(주소, 응답 원문)은 로그용이고, 클라이언트에는 코드와 고정 문구만 전달한다.
 */
@Slf4j
@Component
public class AiClient {

	private final RestClient restClient;
	private final AiProperties properties;

	public AiClient(@Qualifier("aiRestClient") RestClient restClient, AiProperties properties) {
		this.restClient = restClient;
		this.properties = properties;
	}

	/**
	 * 섹션별 그림·수식 페이지 분석 요청
	 */
	public AiAnalyzeResponse sendSectionRequest(AiRequestDto dto) {
		int sectionCount = dto.getSections() != null ? dto.getSections().size() : 0;
		int formulaCount = dto.getFormulaPages() != null ? dto.getFormulaPages().size() : 0;

		log.info("[AI] analyze request paperId={}, sections={}, formulaPages={}",
			dto.getPaperId(), sectionCount, formulaCount);

		long start = System.currentTimeMillis();

		try {
			AiAnalyzeResponse response = restClient.post()
				.uri(properties.analyzePath())
				.contentType(MediaType.APPLICATION_JSON)
				.body(dto)
				.retrieve()
				.body(AiAnalyzeResponse.class);

			if (response == null) {
				throw new AiClientException(
					"AI_BAD_RESPONSE", "AI 서버 응답이 올바르지 않습니다.",
					"AI 서버 응답이 비어 있음 paperId=" + dto.getPaperId());
			}

			log.info("[AI] analyze done paperId={}, elapsedMs={}",
				dto.getPaperId(), System.currentTimeMillis() - start);
			return response;

		} catch (RestClientResponseException e) {
			// 4xx/5xx 응답 (예: paper_id 누락 시 400)
			throw new AiClientException(
				"AI_ERROR_RESPONSE", "AI 서버가 오류를 반환했습니다.",
				"AI 서버 오류 status=" + e.getStatusCode().value()
					+ ", body=" + e.getResponseBodyAsString(), e);

		} catch (ResourceAccessException e) {
			// 연결 실패, 타임아웃
			throw new AiClientException(
				"AI_UNAVAILABLE", "AI 서버에 연결할 수 없습니다.",
				"AI 서버 연결 실패 (" + properties.baseUrl() + "): " + e.getMessage(), e);

		} catch (RestClientException e) {
			// 응답 본문을 읽지 못함 (JSON이 아닌 응답, 깨진 JSON 등)
			throw new AiClientException(
				"AI_BAD_RESPONSE", "AI 서버 응답이 올바르지 않습니다.",
				"AI 서버 응답을 읽을 수 없음: " + e.getMessage(), e);
		}
	}

	/**
	 * 전체 텍스트 요청
	 * TODO: AI 서버에 텍스트 분석 API가 아직 없음.
	 *       API가 생기면 sendSectionRequest와 같은 방식으로 구현한다.
	 */
	public void sendFullTextRequest(AiFullTextRequest dto) {
		log.info("[AI] sendFullTextRequest skipped (no endpoint) paperId={}, textLength={}",
			dto.getPaperId(),
			dto.getFullText() != null ? dto.getFullText().length() : 0
		);
	}
}