package dddan.paper_summary.parse.dto;

import lombok.*;
import java.util.List;

/**
 * PDF 파싱 요청에 대한 응답 DTO
 * - storageKey: 이 파싱 결과의 식별자이자 자산 저장 위치의 키 (papers/{storageKey}/...)
 * - 텍스트, 섹션, 표, 그림, 수식 페이지를 구조화하여 포함한다
 * - 파싱 실패는 이 DTO가 아닌 공통 에러 응답(ApiErrorResponse)으로 반환한다
 */
@Getter
@Builder
public class ParseResponseDto {
	private String storageKey;
	private TextResultDto text;
	private List<SectionResultDto> sections;
	private List<TableResultDto> tables;
	private List<FigureResultDto> figures;
	private List<FormulaPageResultDto> formulaPages;
}