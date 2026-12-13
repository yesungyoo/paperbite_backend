package dddan.paper_summary.parse.controller;

import dddan.paper_summary.parse.domain.ParseUseCase;
import dddan.paper_summary.parse.domain.model.ParseResult;
import dddan.paper_summary.parse.web.ParseDtoMapper;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.web.multipart.MaxUploadSizeExceededException;

import java.util.List;

import static org.hamcrest.Matchers.not;
import static org.hamcrest.Matchers.containsString;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.BDDMockito.given;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/**
 * 파싱 API의 상태 코드와 공통 에러 형식({code, message})을 확인한다.
 */
@WebMvcTest(ParseController.class)
@Import(ParseDtoMapper.class)
class ParseControllerErrorTest {

	@Autowired
	MockMvc mockMvc;

	@MockitoBean
	ParseUseCase parseUseCase;

	private static final MockMultipartFile PDF =
		new MockMultipartFile("file", "a.pdf", "application/pdf", "%PDF-1.4".getBytes());

	@Test
	@DisplayName("성공하면 200과 storageKey를 반환한다")
	void success() throws Exception {
		given(parseUseCase.parse(any())).willReturn(
			ParseResult.success(null, "key-1", null, List.of(), List.of(), List.of(), List.of()));

		mockMvc.perform(multipart("/api/parse/pdf").file(PDF))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.storageKey").value("key-1"));
	}

	@Test
	@DisplayName("file 파트가 없으면 400 MISSING_PARAMETER")
	void missingFile() throws Exception {
		mockMvc.perform(multipart("/api/parse/pdf").param("title", "x"))
			.andExpect(status().isBadRequest())
			.andExpect(jsonPath("$.code").value("MISSING_PARAMETER"));
	}

	@Test
	@DisplayName("빈 파일이면 400 EMPTY_FILE")
	void emptyFile() throws Exception {
		MockMultipartFile empty = new MockMultipartFile("file", "a.pdf", "application/pdf", new byte[0]);

		mockMvc.perform(multipart("/api/parse/pdf").file(empty))
			.andExpect(status().isBadRequest())
			.andExpect(jsonPath("$.code").value("EMPTY_FILE"));
	}

	@Test
	@DisplayName("multipart가 아니면 415")
	void notMultipart() throws Exception {
		mockMvc.perform(post("/api/parse/pdf").contentType(MediaType.APPLICATION_JSON).content("{}"))
			.andExpect(status().isUnsupportedMediaType())
			.andExpect(jsonPath("$.code").value("HTTP_415"));
	}

	@Test
	@DisplayName("업로드 크기 초과면 413 FILE_TOO_LARGE")
	void fileTooLarge() throws Exception {
		given(parseUseCase.parse(any())).willThrow(new MaxUploadSizeExceededException(50));

		mockMvc.perform(multipart("/api/parse/pdf").file(PDF))
			.andExpect(status().isPayloadTooLarge())
			.andExpect(jsonPath("$.code").value("FILE_TOO_LARGE"));
	}

	@Test
	@DisplayName("파싱 실패면 422 PARSE_FAILED")
	void parseFailed() throws Exception {
		given(parseUseCase.parse(any())).willReturn(ParseResult.error(null, "broken pdf"));

		mockMvc.perform(multipart("/api/parse/pdf").file(PDF))
			.andExpect(status().isUnprocessableEntity())
			.andExpect(jsonPath("$.code").value("PARSE_FAILED"));
	}

	@Test
	@DisplayName("저장소 실패면 500 STORAGE_FAILED")
	void storageFailed() throws Exception {
		given(parseUseCase.parse(any())).willReturn(ParseResult.storageError(null, "gcs down"));

		mockMvc.perform(multipart("/api/parse/pdf").file(PDF))
			.andExpect(status().isInternalServerError())
			.andExpect(jsonPath("$.code").value("STORAGE_FAILED"));
	}

	@Test
	@DisplayName("예상하지 못한 예외는 500 INTERNAL_ERROR이고 내부 메시지를 노출하지 않는다")
	void unexpectedError() throws Exception {
		given(parseUseCase.parse(any())).willThrow(new IllegalStateException("secret C:\\internal\\path"));

		mockMvc.perform(multipart("/api/parse/pdf").file(PDF))
			.andExpect(status().isInternalServerError())
			.andExpect(jsonPath("$.code").value("INTERNAL_ERROR"))
			.andExpect(content().string(not(containsString("secret"))));
	}

	@Test
	@DisplayName("없는 주소는 404")
	void notFound() throws Exception {
		mockMvc.perform(get("/api/nothing"))
			.andExpect(status().isNotFound())
			.andExpect(jsonPath("$.code").value("HTTP_404"));
	}
}