package dddan.paper_summary.parse.dto;

import lombok.*;

/**
 * 수식 페이지 하나에 대한 응답 DTO
 * - order: AI 요청(formula_pages)에 보낸 순서 (1부터, AI 결과의 page 값과 같음)
 * - pageNumber: 실제 PDF 페이지 번호 (1부터)
 * - imagePath: 페이지 이미지 저장 경로 (objectName)
 */
@Getter @Builder @NoArgsConstructor @AllArgsConstructor
public class FormulaPageResultDto {
	private int order;
	private int pageNumber;
	private String imagePath;
}