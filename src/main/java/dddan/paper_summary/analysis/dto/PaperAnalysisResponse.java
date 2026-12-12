package dddan.paper_summary.analysis.dto;

import dddan.paper_summary.ai.dto.AiAnalyzeResponse;
import dddan.paper_summary.common.error.ApiErrorResponse;
import dddan.paper_summary.parse.dto.ParseResponseDto;

/**
 * 논문 분석 API 응답
 * - parse: 파싱 결과 (항상 포함)
 * - ai: AI 분석 결과 (실패 시 null)
 * - aiError: AI 분석 실패 사유 {code, message} (성공 시 null)
 */
public record PaperAnalysisResponse(
	String analysisId,
	ParseResponseDto parse,
	AiAnalyzeResponse ai,
	ApiErrorResponse aiError
) {
}