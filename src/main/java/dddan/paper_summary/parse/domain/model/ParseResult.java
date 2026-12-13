package dddan.paper_summary.parse.domain.model;

import lombok.*;

import java.util.List;

/**
 * PDF 파싱 전체 결과를 표현하는 도메인 결과 객체
 * - ParseUseCase의 최종 반환 타입
 * - 성공/실패 여부 + 파싱 산출물(Text / Section / Table / Figure / 수식 페이지)을 도메인 모델 그대로 포함
 * - 실패 시 실패 종류(PARSE: PDF 처리 실패, STORAGE: 저장소 실패)를 함께 담는다
 * - API 응답용 변환은 컨트롤러 계층(ParseDtoMapper)이 담당한다
 */
@Getter
@Builder
@AllArgsConstructor
@NoArgsConstructor
public class ParseResult {

	/** 실패 종류 */
	public enum FailureType {
		PARSE,      // PDF를 읽거나 추출하지 못함
		STORAGE     // 추출은 됐지만 저장소에 저장하지 못함
	}

	private Long paperId;              // 클라이언트가 보낸 ID (메타데이터, 저장 경로에는 쓰지 않음)
	private String storageKey;         // 실제로 자산 저장에 쓴 키 (papers/{storageKey}/...)

	private boolean success;           // 성공 여부
	private FailureType failureType;   // 실패 시 종류 (성공이면 null)
	private String errorMessage;       // 실패 시 메시지 (로그용)

	private TextAsset text;
	private List<SectionAsset> sections;
	private List<TableAsset> tables;            // sectionOrder 매핑 + 저장 경로 반영된 상태
	private List<FigureAsset> figures;          // sectionOrder 매핑 + 저장 경로 반영된 상태
	private List<PageImageAsset> formulaPages;  // 수식 페이지 이미지 (저장 경로 반영된 상태)

	public boolean isSuccess() {
		return success;
	}

	public static ParseResult empty(Long paperId) {
		return ParseResult.builder()
			.paperId(paperId)
			.success(true)
			.text(null)
			.sections(List.of())
			.tables(List.of())
			.figures(List.of())
			.formulaPages(List.of())
			.build();
	}

	/**
	 * 성공 결과
	 */
	public static ParseResult success(Long paperId,
		String storageKey,
		TextAsset text,
		List<SectionAsset> sections,
		List<TableAsset> tables,
		List<FigureAsset> figures,
		List<PageImageAsset> formulaPages) {
		return ParseResult.builder()
			.paperId(paperId)
			.storageKey(storageKey)
			.success(true)
			.text(text)
			.sections(sections != null ? sections : List.of())
			.tables(tables != null ? tables : List.of())
			.figures(figures != null ? figures : List.of())
			.formulaPages(formulaPages != null ? formulaPages : List.of())
			.build();
	}

	/** 파싱 실패 (PDF를 읽거나 추출하지 못함) */
	public static ParseResult error(Long paperId, String message) {
		return failure(paperId, FailureType.PARSE, message);
	}

	/** 저장소 실패 (추출은 됐지만 저장하지 못함) */
	public static ParseResult storageError(Long paperId, String message) {
		return failure(paperId, FailureType.STORAGE, message);
	}

	private static ParseResult failure(Long paperId, FailureType type, String message) {
		return ParseResult.builder()
			.paperId(paperId)
			.success(false)
			.failureType(type)
			.errorMessage(message)
			.text(null)
			.sections(List.of())
			.tables(List.of())
			.figures(List.of())
			.formulaPages(List.of())
			.build();
	}
}