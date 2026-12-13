package dddan.paper_summary.arxiv.controller;

import dddan.paper_summary.analysis.PaperAnalysisService;
import dddan.paper_summary.analysis.dto.PaperAnalysisResponse;
import dddan.paper_summary.arxiv.dto.ArxivAnalysisResponse;
import dddan.paper_summary.arxiv.dto.ArxivPaperDto;
import dddan.paper_summary.arxiv.service.ArxivException;
import dddan.paper_summary.arxiv.service.ArxivService;
import dddan.paper_summary.common.error.ApiErrorResponse;
import dddan.paper_summary.common.error.ApiException;
import dddan.paper_summary.parse.web.ParseDtoMapper;
import dddan.paper_summary.parse.web.ParseFailureMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

@RestController
@RequiredArgsConstructor
@RequestMapping("/api/arxiv")
public class ArxivController {

	private final ArxivService arxivService;
	private final ParseDtoMapper parseDtoMapper;

	/**
	 * 제목 기반 논문 검색
	 * - 빈 검색어: 400, 결과 없음: 404, arXiv 연결 실패: 502
	 */
	@GetMapping("/search")
	public ResponseEntity<List<ArxivPaperDto>> searchByTitle(@RequestParam String query) {
		if (query == null || query.isBlank()) {
			throw new ApiException(HttpStatus.BAD_REQUEST, "MISSING_PARAMETER", "query 파라미터가 비어 있습니다.");
		}

		List<ArxivPaperDto> papers = arxivService.search(query);
		if (papers.isEmpty()) {
			throw new ApiException(HttpStatus.NOT_FOUND, "ARXIV_NOT_FOUND", "검색 결과가 없습니다.");
		}
		return ResponseEntity.ok(papers);
	}

	/**
	 * 논문 URL → 메타데이터 조회 → PDF 다운로드 → 분석(파싱 + AI)
	 * - 파싱 실패: 422 PARSE_FAILED / 저장소 실패: 500 STORAGE_FAILED
	 * - AI 실패: 200 + analysis.aiError
	 */
	@PostMapping("/upload")
	public ResponseEntity<ArxivAnalysisResponse> upload(@RequestBody Map<String, String> request) {
		String url = request.get("url");

		if (url == null || url.isBlank()) {
			throw new ApiException(HttpStatus.BAD_REQUEST, "MISSING_PARAMETER", "url 파라미터가 비어 있습니다.");
		}

		ArxivService.UploadResult result = arxivService.uploadPaperFromUrl(url);
		PaperAnalysisService.Result analysis = result.analysis();

		if (!analysis.parseResult().isSuccess()) {
			throw ParseFailureMapper.toApiException(analysis.parseResult());
		}

		return ResponseEntity.ok(new ArxivAnalysisResponse(
			result.paper(),
			PaperAnalysisResponse.of(analysis, parseDtoMapper.toResponseDto(analysis.parseResult()))
		));
	}

	/**
	 * arXiv 연동 실패 → 상태 코드·에러 코드 (상세 내용은 서비스 로그에 남음)
	 */
	@ExceptionHandler(ArxivException.class)
	public ResponseEntity<ApiErrorResponse> handleArxiv(ArxivException e) {
		return switch (e.getReason()) {
			case INVALID_URL -> error(HttpStatus.BAD_REQUEST, "INVALID_ARXIV_URL", "arXiv 논문 주소 형식이 올바르지 않습니다.");
			case NOT_FOUND -> error(HttpStatus.NOT_FOUND, "ARXIV_NOT_FOUND", "해당 URL의 논문을 찾을 수 없습니다.");
			case UNAVAILABLE -> error(HttpStatus.BAD_GATEWAY, "ARXIV_UNAVAILABLE", "arXiv 서버에 연결할 수 없습니다.");
			case BAD_RESPONSE -> error(HttpStatus.BAD_GATEWAY, "ARXIV_BAD_RESPONSE", "arXiv 응답을 읽을 수 없습니다.");
			case DOWNLOAD_FAILED -> error(HttpStatus.BAD_GATEWAY, "ARXIV_DOWNLOAD_FAILED", "arXiv에서 PDF를 받을 수 없습니다.");
			case PDF_TOO_LARGE -> error(HttpStatus.PAYLOAD_TOO_LARGE, "FILE_TOO_LARGE", "arXiv PDF가 허용 크기를 초과했습니다.");
		};
	}

	private ResponseEntity<ApiErrorResponse> error(HttpStatus status, String code, String message) {
		return ResponseEntity.status(status).body(new ApiErrorResponse(code, message));
	}
}