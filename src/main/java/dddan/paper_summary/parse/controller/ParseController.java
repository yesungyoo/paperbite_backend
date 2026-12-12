package dddan.paper_summary.parse.controller;

import dddan.paper_summary.common.error.ApiException;
import dddan.paper_summary.parse.dto.ParseRequestDto;
import dddan.paper_summary.parse.dto.ParseResponseDto;
import dddan.paper_summary.parse.domain.model.PaperRef;
import dddan.paper_summary.parse.domain.ParseUseCase;
import lombok.RequiredArgsConstructor;

import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

import lombok.extern.slf4j.Slf4j;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

/**
 * PDF 파일 업로드 요청을 받아 ParseUseCase에 위임하고 결과를 JSON으로 반환하는 API Controller
 * - Controller는 파싱 로직을 직접 수행하지 않는다.
 * - 추출기들이 로컬 파일 경로(localPath)를 기준으로 동작하므로,
 *   업로드된 PDF는 임시 파일로 저장한 뒤 경로를 넘기고 파싱이 끝나면 삭제한다.
 * - 이 계층은 HTTP ↔ 도메인 경계 역할만 담당한다.
 */

@Slf4j
@RestController
@RequestMapping("/api/parse")
@RequiredArgsConstructor
@Validated
public class ParseController {

	private final ParseUseCase parseUseCase;      // app 레이어 유스케이스(오케스트레이터)
	private final ParseDtoMapper mapper;          // DTO ↔ 도메인 매핑 전담

	@PostMapping(
		value = "/pdf",
		consumes = MediaType.MULTIPART_FORM_DATA_VALUE,
		produces = MediaType.APPLICATION_JSON_VALUE
	)
	public ResponseEntity<ParseResponseDto> parsePdf(
		@RequestPart("file") MultipartFile file,
		@RequestPart(value = "meta", required = false) ParseRequestDto meta
	) throws IOException {

		if (file == null || file.isEmpty()) {
			throw new ApiException(HttpStatus.BAD_REQUEST, "EMPTY_FILE", "업로드된 파일이 비어 있습니다.");
		}

		// meta는 선택값
		Long paperId = (meta != null) ? meta.getPaperId() : null;

		// 업로드 PDF를 임시 파일로 저장 (추출기가 localPath를 사용)
		Path tempPdf = Files.createTempFile("paperbite-upload-", ".pdf");

		try {
			file.transferTo(tempPdf);

			PaperRef ref = PaperRef.builder()
				.paperId(paperId)
				.filename(file.getOriginalFilename())
				.localPath(tempPdf.toString())
				.inputStreamSupplier(() -> Files.newInputStream(tempPdf))
				.build();

			var result = parseUseCase.parse(ref);
			if (!result.isSuccess()) {
				// 상세 원인은 ParseService 로그에 남아 있음
				throw new ApiException(HttpStatus.UNPROCESSABLE_ENTITY, "PARSE_FAILED", "PDF를 파싱할 수 없습니다.");
			}
			return ResponseEntity.ok(mapper.toResponseDto(result));

		} finally {
			// 성공/실패와 관계없이 임시 파일 삭제
			try {
				Files.deleteIfExists(tempPdf);
			} catch (IOException e) {
				log.warn("임시 PDF 삭제 실패: {}", tempPdf, e);
			}
		}
	}
}
