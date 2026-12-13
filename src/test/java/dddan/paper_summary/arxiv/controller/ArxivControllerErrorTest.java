package dddan.paper_summary.arxiv.controller;

import dddan.paper_summary.analysis.PaperAnalysisService;
import dddan.paper_summary.arxiv.service.ArxivService;
import dddan.paper_summary.parse.domain.model.ParseResult;
import dddan.paper_summary.parse.web.ParseDtoMapper;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import dddan.paper_summary.arxiv.service.ArxivException;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.util.List;

import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.BDDMockito.given;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/**
 * arXiv API의 상태 코드와 공통 에러 형식({code, message})을 확인한다.
 */
@WebMvcTest(ArxivController.class)
@Import(ParseDtoMapper.class)
class ArxivControllerErrorTest {

	@Autowired
	MockMvc mockMvc;

	@MockitoBean
	ArxivService arxivService;

	// language=json
	private static final String UPLOAD_BODY = "{\"url\":\"https://arxiv.org/abs/1706.03762\"}";

	@Test
	@DisplayName("빈 검색어는 400 MISSING_PARAMETER")
	void blankQuery() throws Exception {
		mockMvc.perform(get("/api/arxiv/search").param("query", " "))
			.andExpect(status().isBadRequest())
			.andExpect(jsonPath("$.code").value("MISSING_PARAMETER"));
	}

	@Test
	@DisplayName("검색 결과가 없으면 404 ARXIV_NOT_FOUND")
	void noSearchResult() throws Exception {
		given(arxivService.search(anyString())).willReturn(List.of());

		mockMvc.perform(get("/api/arxiv/search").param("query", "nothing"))
			.andExpect(status().isNotFound())
			.andExpect(jsonPath("$.code").value("ARXIV_NOT_FOUND"));
	}

	@Test
	@DisplayName("arXiv 연결 실패는 502 ARXIV_UNAVAILABLE")
	void arxivUnavailable() throws Exception {
		given(arxivService.search(anyString())).willThrow(
			new ArxivException(ArxivException.Reason.UNAVAILABLE, "connection refused"));

		mockMvc.perform(get("/api/arxiv/search").param("query", "attention"))
			.andExpect(status().isBadGateway())
			.andExpect(jsonPath("$.code").value("ARXIV_UNAVAILABLE"));
	}

	@Test
	@DisplayName("업로드 본문이 깨진 JSON이면 400 INVALID_REQUEST")
	void brokenJson() throws Exception {
		// language=text
		String brokenBody = "{bad";

		mockMvc.perform(post("/api/arxiv/upload").contentType(MediaType.APPLICATION_JSON).content(brokenBody))
			.andExpect(status().isBadRequest())
			.andExpect(jsonPath("$.code").value("INVALID_REQUEST"));
	}

	@Test
	@DisplayName("업로드 url이 비면 400 MISSING_PARAMETER")
	void blankUrl() throws Exception {
		mockMvc.perform(post("/api/arxiv/upload").contentType(MediaType.APPLICATION_JSON).content("{\"url\":\"\"}"))
			.andExpect(status().isBadRequest())
			.andExpect(jsonPath("$.code").value("MISSING_PARAMETER"));
	}

	@ParameterizedTest(name = "{0} → {1} {2}")
	@DisplayName("업로드 실패 종류별 상태 코드와 에러 코드, 상세 내용은 노출하지 않음")
	@CsvSource({
		"INVALID_URL, 400, INVALID_ARXIV_URL",
		"NOT_FOUND, 404, ARXIV_NOT_FOUND",
		"UNAVAILABLE, 502, ARXIV_UNAVAILABLE",
		"BAD_RESPONSE, 502, ARXIV_BAD_RESPONSE",
		"DOWNLOAD_FAILED, 502, ARXIV_DOWNLOAD_FAILED",
		"PDF_TOO_LARGE, 413, FILE_TOO_LARGE"
	})
	void uploadFailure(ArxivException.Reason reason, int status, String code) throws Exception {
		given(arxivService.uploadPaperFromUrl(anyString()))
			.willThrow(new ArxivException(reason, "secret-detail"));

		mockMvc.perform(post("/api/arxiv/upload").contentType(MediaType.APPLICATION_JSON).content(UPLOAD_BODY))
			.andExpect(status().is(status))
			.andExpect(jsonPath("$.code").value(code))
			.andExpect(content().string(not(containsString("secret-detail"))));
	}

	@Test
	@DisplayName("업로드 후 파싱 실패면 422 PARSE_FAILED")
	void uploadParseFailed() throws Exception {
		given(arxivService.uploadPaperFromUrl(anyString())).willReturn(new ArxivService.UploadResult(
			null, new PaperAnalysisService.Result("a-1", ParseResult.error(null, "broken pdf"), null, null)));

		mockMvc.perform(post("/api/arxiv/upload").contentType(MediaType.APPLICATION_JSON).content(UPLOAD_BODY))
			.andExpect(status().isUnprocessableEntity())
			.andExpect(jsonPath("$.code").value("PARSE_FAILED"));
	}

	@Test
	@DisplayName("업로드 후 저장소 실패면 500 STORAGE_FAILED")
	void uploadStorageFailed() throws Exception {
		given(arxivService.uploadPaperFromUrl(anyString())).willReturn(new ArxivService.UploadResult(
			null, new PaperAnalysisService.Result("a-1", ParseResult.storageError(null, "gcs down"), null, null)));

		mockMvc.perform(post("/api/arxiv/upload").contentType(MediaType.APPLICATION_JSON).content(UPLOAD_BODY))
			.andExpect(status().isInternalServerError())
			.andExpect(jsonPath("$.code").value("STORAGE_FAILED"));
	}
}