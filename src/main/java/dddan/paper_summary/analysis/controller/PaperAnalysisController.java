package dddan.paper_summary.analysis.controller;

import dddan.paper_summary.analysis.PaperAnalysisService;
import dddan.paper_summary.analysis.dto.PaperAnalysisResponse;
import dddan.paper_summary.common.error.ApiException;
import dddan.paper_summary.parse.controller.ParseDtoMapper;
import dddan.paper_summary.parse.controller.ParseFailureMapper;
import dddan.paper_summary.parse.domain.model.PaperRef;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

/**
 * 논문 PDF 업로드 → 파싱 → AI 분석까지 한 번에 수행하는 API
 * - 파싱만 필요하면 /api/parse/pdf 를 사용한다.
 */
@Slf4j
@RestController
@RequestMapping("/api/analysis")
@RequiredArgsConstructor
public class PaperAnalysisController {

	private final PaperAnalysisService analysisService;
	private final ParseDtoMapper parseDtoMapper;

	@PostMapping(
		value = "/pdf",
		consumes = MediaType.MULTIPART_FORM_DATA_VALUE,
		produces = MediaType.APPLICATION_JSON_VALUE
	)
	public ResponseEntity<PaperAnalysisResponse> analyzePdf(
		@RequestPart("file") MultipartFile file,
		@RequestParam(value = "title", required = false) String title
	) throws IOException {

		if (file == null || file.isEmpty()) {
			throw new ApiException(HttpStatus.BAD_REQUEST, "EMPTY_FILE", "업로드된 파일이 비어 있습니다.");
		}

		String paperTitle = (title != null && !title.isBlank())
			? title
			: stripExtension(file.getOriginalFilename());

		// 추출기가 localPath를 사용하므로 임시 파일로 저장 후 끝나면 삭제
		Path tempPdf = Files.createTempFile("paperbite-analysis-", ".pdf");

		try {
			file.transferTo(tempPdf);

			PaperRef ref = PaperRef.builder()
				.paperId(null)
				.filename(file.getOriginalFilename())
				.localPath(tempPdf.toString())
				.inputStreamSupplier(() -> Files.newInputStream(tempPdf))
				.build();

			PaperAnalysisService.Result result = analysisService.analyze(ref, paperTitle);
			if (!result.parseResult().isSuccess()) {
				// 파싱이 실패하면 AI 분석도 할 수 없으므로 실패로 응답
				throw ParseFailureMapper.toApiException(result.parseResult());
			}
			return ResponseEntity.ok(new PaperAnalysisResponse(
				result.analysisId(),
				parseDtoMapper.toResponseDto(result.parseResult()),
				result.aiResult(),
				result.aiError()
			));

		} finally {
			try {
				Files.deleteIfExists(tempPdf);
			} catch (IOException e) {
				log.warn("임시 PDF 삭제 실패: {}", tempPdf, e);
			}
		}
	}

	/** "attention.pdf" → "attention", 이름이 없으면 "untitled" */
	private String stripExtension(String filename) {
		if (filename == null || filename.isBlank()) return "untitled";
		int dot = filename.lastIndexOf('.');
		return (dot > 0) ? filename.substring(0, dot) : filename;
	}
}