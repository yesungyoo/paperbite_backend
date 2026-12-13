package dddan.paper_summary.ai.dto;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;

import java.util.List;

/**
 * AI 서버 POST /analyze 응답
 * - 필드명은 AI 서버 응답(snake_case)과 동일하게 맞춘다.
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public record AiAnalyzeResponse(
	@JsonProperty("paper_id") String paperId,
	@JsonProperty("title") String title,
	@JsonProperty("table_of_contents") String tableOfContents,
	@JsonProperty("formula_results") List<FormulaResult> formulaResults,
	@JsonProperty("section_image_results") List<SectionImageResult> sectionImageResults
) {

	/**
	 * 수식 페이지 1장에 대한 분석 결과
	 * - page: formula_pages로 보낸 순서 (1부터, 실제 PDF 페이지 번호가 아님)
	 *   → 실제 페이지는 파싱 응답의 formulaPages(order ↔ pageNumber)로 확인
	 */
	@JsonIgnoreProperties(ignoreUnknown = true)
	public record FormulaResult(
		@JsonProperty("page") int page,
		@JsonProperty("result") String result
	) {}

	/** 섹션별 그림 분석 결과 */
	@JsonIgnoreProperties(ignoreUnknown = true)
	public record SectionImageResult(
		@JsonProperty("section_id") int sectionId,
		@JsonProperty("section_title") String sectionTitle,
		@JsonProperty("figures") List<FigureResult> figures
	) {}

	/** 그림 1장에 대한 분석 결과 */
	@JsonIgnoreProperties(ignoreUnknown = true)
	public record FigureResult(
		@JsonProperty("figure_index") int figureIndex,
		@JsonProperty("figure_path") String figurePath,
		@JsonProperty("result") String result
	) {}
}