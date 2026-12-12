package dddan.paper_summary.analysis;

import dddan.paper_summary.ai.client.AiClient;
import dddan.paper_summary.ai.client.AiClientException;
import dddan.paper_summary.ai.dto.AiAnalyzeResponse;
import dddan.paper_summary.ai.dto.AiRequestDto;
import dddan.paper_summary.ai.mapper.AiRequestMapper;
import dddan.paper_summary.common.error.ApiErrorResponse;
import dddan.paper_summary.parse.domain.ParseUseCase;
import dddan.paper_summary.parse.domain.model.PaperRef;
import dddan.paper_summary.parse.domain.model.ParseResult;
import dddan.paper_summary.parse.domain.model.SectionAsset;
import dddan.paper_summary.parse.domain.model.PageImageAsset;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * 논문 분석 흐름을 조율하는 상위 서비스
 * - 파싱(ParseUseCase) → AI 요청 변환(AiRequestMapper) → AI 분석(AiClient)
 * - 파싱 서비스는 파싱만, AI 클라이언트는 통신만 담당하고 흐름은 여기서 묶는다.
 * - AI 호출이 실패해도 파싱 결과는 버리지 않고 aiError({code, message})로 이유를 함께 반환한다.
 * - aiError에는 내부 주소·응답 원문을 담지 않고, 상세 내용은 로그로만 남긴다.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class PaperAnalysisService {

	private final ParseUseCase parseUseCase;
	private final AiClient aiClient;

	public Result analyze(PaperRef ref, String title) {
		// AI 서버는 paper_id가 필수 - 아직 Paper 엔티티가 없어 분석 요청마다 ID를 만든다
		// TODO: Paper 엔티티 도입 후 DB ID로 대체
		String analysisId = UUID.randomUUID().toString();

		// 1) 파싱 (analysisId를 저장 키로 사용 → AI paper_id와 저장 경로가 같은 키)
		ParseResult parseResult = parseUseCase.parse(
			ref.toBuilder().storageKey(analysisId).build());
		if (!parseResult.isSuccess()) {
			log.warn("[ANALYSIS] analysisId={} parse failed, skip AI: {}",
				analysisId, parseResult.getErrorMessage());
			return new Result(analysisId, parseResult, null,
				new ApiErrorResponse("PARSE_FAILED", "파싱에 실패해 AI 분석을 건너뛰었습니다."));
		}

		// 2) AI 요청 변환
		String tableOfContents = parseResult.getSections().stream()
			.map(SectionAsset::getTitle)
			.collect(Collectors.joining("\n"));

		List<String> formulaPages = parseResult.getFormulaPages().stream()
			.map(PageImageAsset::getImagePath)
			.toList();

		AiRequestDto aiRequest = AiRequestMapper.toAiRequest(
			analysisId,
			title,
			tableOfContents,
			formulaPages,                 // 수식이 있는 페이지 이미지 경로
			parseResult.getSections(),
			parseResult.getTables(),
			parseResult.getFigures()
		);

		// 3) AI 분석
		try {
			AiAnalyzeResponse aiResult = aiClient.sendSectionRequest(aiRequest);
			return new Result(analysisId, parseResult, aiResult, null);

		} catch (AiClientException e) {
			// 상세 내용(주소, 응답 원문)은 로그에만 남김
			log.warn("[ANALYSIS] analysisId={} AI failed code={}: {}",
				analysisId, e.getCode(), e.getMessage());
			return new Result(analysisId, parseResult, null,
				new ApiErrorResponse(e.getCode(), e.getPublicMessage()));
		}
	}

	/**
	 * 분석 결과
	 *
	 * @param analysisId  분석 요청 ID (AI 서버에 paper_id로 전달)
	 * @param parseResult 파싱 결과
	 * @param aiResult    AI 분석 결과 (실패 시 null)
	 * @param aiError     AI 분석 실패 사유 (성공 시 null)
	 */
	public record Result(
		String analysisId,
		ParseResult parseResult,
		AiAnalyzeResponse aiResult,
		ApiErrorResponse aiError
	) {}
}