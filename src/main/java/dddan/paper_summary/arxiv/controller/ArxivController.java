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
import org.springframework.http.*;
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
	 */
	@GetMapping("/search")
	public ResponseEntity<?> searchByTitle(@RequestParam String query) {
		if (query == null || query.isBlank()) {
			return ResponseEntity
				.badRequest()
				.body(Map.of("error", "query 파라미터가 비어 있습니다."));
		}

		String xml = arxivService.searchPapersByTitle(query);
		List<ArxivPaperDto> papers = arxivService.parseArxivResponse(xml);

		if (papers.isEmpty()) {
			return ResponseEntity
				.status(HttpStatus.NOT_FOUND)
				.body(Map.of("error", "검색 결과가 없습니다."));
		}

		return ResponseEntity.ok(papers);
	}

	/**
	 * 논문 URL → 메타데이터 조회 → PDF 다운로드 → 분석(파싱 + AI)
	 * - 파싱 실패: 422 PARSE_FAILED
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