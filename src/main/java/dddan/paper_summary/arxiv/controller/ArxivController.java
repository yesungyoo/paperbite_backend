package dddan.paper_summary.arxiv.controller;

import dddan.paper_summary.analysis.PaperAnalysisService;
import dddan.paper_summary.analysis.dto.PaperAnalysisResponse;
import dddan.paper_summary.arxiv.dto.ArxivAnalysisResponse;
import dddan.paper_summary.arxiv.dto.ArxivPaperDto;
import dddan.paper_summary.arxiv.service.ArxivService;
import dddan.paper_summary.common.error.ApiException;
import dddan.paper_summary.parse.controller.ParseDtoMapper;
import dddan.paper_summary.parse.controller.ParseFailureMapper;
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
			new PaperAnalysisResponse(
				analysis.analysisId(),
				parseDtoMapper.toResponseDto(analysis.parseResult()),
				analysis.aiResult(),
				analysis.aiError()
			)
		));
	}
}