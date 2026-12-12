package dddan.paper_summary.parse.domain.model;

import lombok.*;

import java.util.List;

/**
 * PDF 파싱 전체 결과를 표현하는 도메인 결과 객체
 * - ParseUseCase의 최종 반환 타입
 * - 성공/실패 여부 + 파싱 산출물(Text / Section / Table / Figure)을 도메인 모델 그대로 포함
 * - API 응답용 변환은 컨트롤러 계층(ParseDtoMapper)이 담당한다
 */
@Getter
@Builder
@AllArgsConstructor
@NoArgsConstructor
public class ParseResult {

	private Long paperId;

	private boolean success;           // 성공 여부
	private String errorMessage;       // 실패 시 메시지

	private TextAsset text;
	private List<SectionAsset> sections;
	private List<TableAsset> tables;    // sectionOrder 매핑 + 저장 경로/URL 반영된 상태
	private List<FigureAsset> figures;  // sectionOrder 매핑 + 저장 경로/URL 반영된 상태

	public boolean isSuccess() {
		return success;
	}

	public static ParseResult empty(Long paperId) {
		return ParseResult.builder()
			.paperId(paperId)
			.success(true)
			.errorMessage(null)
			.text(null)
			.sections(List.of())
			.tables(List.of())
			.figures(List.of())
			.build();
	}

	/**
	 * 성공 결과
	 */
	public static ParseResult success(Long paperId,
		TextAsset text,
		List<SectionAsset> sections,
		List<TableAsset> tables,
		List<FigureAsset> figures) {
		return ParseResult.builder()
			.paperId(paperId)
			.success(true)
			.errorMessage(null)
			.text(text)
			.sections(sections != null ? sections : List.of())
			.tables(tables != null ? tables : List.of())
			.figures(figures != null ? figures : List.of())
			.build();
	}

	/**
	 * 예전 시그니처 호환용
	 */
	public static ParseResult success(Long paperId,
		TextAsset text,
		List<TableAsset> tables) {
		return success(paperId, text, List.of(), tables, List.of());
	}

	// 파싱 실패용 (에러 내용은 errorMessage에만 담는다)
	public static ParseResult error(Long paperId, String message) {
		return ParseResult.builder()
			.paperId(paperId)
			.success(false)
			.errorMessage(message)
			.text(null)
			.sections(List.of())
			.tables(List.of())
			.figures(List.of())
			.build();
	}
}