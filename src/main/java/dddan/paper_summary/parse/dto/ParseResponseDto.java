package dddan.paper_summary.parse.dto;

import lombok.*;
import java.util.List;

/**
 * PDF 파싱 요청에 대한 응답 DTO
 * - 서버가 PDF 파싱을 수행한 뒤 클라이언트에게 반환하는 최종 결과 객체
 * - 텍스트, 섹션, 표, 그림 등 파싱된 자산들을 구조화하여 포함한다
 * - storageKey: 표·그림이 저장된 위치의 키 (papers/{storageKey}/...)
 * - 파싱 실패는 이 DTO가 아닌 공통 에러 응답(ApiErrorResponse)으로 반환한다
 */
@Getter
@Builder
public class ParseResponseDto {
	private String paperId;
	private String storageKey;
	private TextResultDto text;
	private List<SectionResultDto> sections;
	private List<TableResultDto> tables;
	private List<FigureResultDto> figures;
}