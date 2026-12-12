package dddan.paper_summary.arxiv.dto;

import dddan.paper_summary.analysis.dto.PaperAnalysisResponse;

/**
 * arXiv 업로드 API 응답
 * - paper: arXiv 메타데이터 (제목, 저자, 초록 등)
 * - analysis: 분석 결과 (파싱 + AI), /api/analysis/pdf 응답과 같은 형식
 */
public record ArxivAnalysisResponse(
	ArxivPaperDto paper,
	PaperAnalysisResponse analysis
) {
}