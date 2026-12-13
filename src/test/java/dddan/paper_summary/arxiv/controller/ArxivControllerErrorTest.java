package dddan.paper_summary.arxiv.controller;

import dddan.paper_summary.arxiv.service.ArxivService;
import dddan.paper_summary.common.error.ApiException;
import dddan.paper_summary.parse.controller.ParseDtoMapper;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.util.List;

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
			new ApiException(HttpStatus.BAD_GATEWAY, "ARXIV_UNAVAILABLE", "arXiv 서버에 연결할 수 없습니다."));

		mockMvc.perform(get("/api/arxiv/search").param("query", "attention"))
			.andExpect(status().isBadGateway())
			.andExpect(jsonPath("$.code").value("ARXIV_UNAVAILABLE"));
	}

	@Test
	@DisplayName("업로드 본문이 깨진 JSON이면 400 INVALID_REQUEST")
	void brokenJson() throws Exception {
		mockMvc.perform(post("/api/arxiv/upload").contentType(MediaType.APPLICATION_JSON).content("{bad"))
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
}