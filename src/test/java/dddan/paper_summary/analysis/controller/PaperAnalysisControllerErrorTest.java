package dddan.paper_summary.analysis.controller;

import dddan.paper_summary.analysis.AiError;
import dddan.paper_summary.analysis.PaperAnalysisService;
import dddan.paper_summary.parse.domain.model.PaperRef;
import dddan.paper_summary.parse.domain.model.ParseResult;
import dddan.paper_summary.parse.web.ParseDtoMapper;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.BDDMockito.given;
import static org.mockito.BDDMockito.then;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/**
 * 분석 API의 상태 코드와 공통 에러 형식({code, message})을 확인한다.
 */
@WebMvcTest(PaperAnalysisController.class)
@Import(ParseDtoMapper.class)
class PaperAnalysisControllerErrorTest {

	@Autowired
	MockMvc mockMvc;

	@MockitoBean
	PaperAnalysisService analysisService;

	private static final MockMultipartFile PDF =
		new MockMultipartFile("file", "a.pdf", "application/pdf", "%PDF-1.4".getBytes());

	private static ParseResult parsed() {
		return ParseResult.success(null, "a-1", null, List.of(), List.of(), List.of(), List.of());
	}

	@Test
	@DisplayName("AI가 실패해도 200이고 파싱 결과와 aiError를 함께 반환한다")
	void aiFailedStillOk() throws Exception {
		given(analysisService.analyze(any(), any())).willReturn(new PaperAnalysisService.Result(
			"a-1", parsed(), null, new AiError("AI_UNAVAILABLE", "AI 서버에 연결할 수 없습니다.")));

		mockMvc.perform(multipart("/api/analysis/pdf").file(PDF))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.analysisId").value("a-1"))
			.andExpect(jsonPath("$.parse.storageKey").value("a-1"))
			.andExpect(jsonPath("$.aiError.code").value("AI_UNAVAILABLE"));
	}

	@Test
	@DisplayName("빈 파일이면 400 EMPTY_FILE")
	void emptyFile() throws Exception {
		MockMultipartFile empty = new MockMultipartFile("file", "a.pdf", "application/pdf", new byte[0]);

		mockMvc.perform(multipart("/api/analysis/pdf").file(empty))
			.andExpect(status().isBadRequest())
			.andExpect(jsonPath("$.code").value("EMPTY_FILE"));
	}

	@Test
	@DisplayName("파싱 실패면 422 PARSE_FAILED")
	void parseFailed() throws Exception {
		given(analysisService.analyze(any(), any())).willReturn(new PaperAnalysisService.Result(
			"a-1", ParseResult.error(null, "broken pdf"), null, null));

		mockMvc.perform(multipart("/api/analysis/pdf").file(PDF))
			.andExpect(status().isUnprocessableEntity())
			.andExpect(jsonPath("$.code").value("PARSE_FAILED"));
	}

	@Test
	@DisplayName("저장소 실패면 500 STORAGE_FAILED")
	void storageFailed() throws Exception {
		given(analysisService.analyze(any(), any())).willReturn(new PaperAnalysisService.Result(
			"a-1", ParseResult.storageError(null, "gcs down"), null, null));

		mockMvc.perform(multipart("/api/analysis/pdf").file(PDF))
			.andExpect(status().isInternalServerError())
			.andExpect(jsonPath("$.code").value("STORAGE_FAILED"));
	}

	@Test
	@DisplayName("요청이 끝나면 임시 PDF를 삭제한다")
	void deletesTempPdf() throws Exception {
		given(analysisService.analyze(any(), any())).willReturn(new PaperAnalysisService.Result(
			"a-1", parsed(), null, null));

		mockMvc.perform(multipart("/api/analysis/pdf").file(PDF))
			.andExpect(status().isOk());

		ArgumentCaptor<PaperRef> ref = ArgumentCaptor.forClass(PaperRef.class);
		then(analysisService).should().analyze(ref.capture(), any());
		assertFalse(Files.exists(Path.of(ref.getValue().getLocalPath())));
	}
}