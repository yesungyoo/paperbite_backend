package dddan.paper_summary.analysis.dto;

import dddan.paper_summary.ai.dto.AiAnalyzeResponse;
import dddan.paper_summary.parse.dto.ParseResponseDto;

/**
 * 논문 분석 API 응답
 *
 * @param analysisId 분석 요청 ID
 * @param parse      파싱 결과 (텍스트, 표, 그림)
 * @param ai         AI 분석 결과 (실패 시 null)
 * @param aiError    AI 분석 실패 사유 (성공 시 null)
 */
public record PaperAnalysisResponse(
	String analysisId,
	ParseResponseDto parse,
	AiAnalyzeResponse ai,
	String aiError
) {}