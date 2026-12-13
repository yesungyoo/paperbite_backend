package dddan.paper_summary.ai.mapper;

import dddan.paper_summary.ai.dto.AiRequestDto;
import dddan.paper_summary.ai.dto.AiSectionRequest;
import dddan.paper_summary.parse.domain.model.FigureAsset;
import dddan.paper_summary.parse.domain.model.SectionAsset;
import dddan.paper_summary.parse.domain.model.TableAsset;

import java.util.*;
import java.util.stream.Collectors;

public final class AiRequestMapper {

	private AiRequestMapper() {
	}

	/**
	 * Parse 결과(도메인 모델) + 메타데이터 → AI 요청용 JSON DTO로 변환
	 */
	public static AiRequestDto toAiRequest(
		String paperId,
		String paperTitle,
		String tableOfContents,
		List<String> formulaPages,          // 수식 페이지 이미지 경로(objectName) 리스트
		List<SectionAsset> sections,        // 섹션 텍스트
		List<TableAsset> tables,            // 표 (sectionOrder 포함)
		List<FigureAsset> figures           // 그림 (sectionOrder 포함)
	) {
		// null 방어
		List<SectionAsset> safeSections =
			sections != null ? sections : Collections.emptyList();
		List<TableAsset> safeTables =
			tables != null ? tables : Collections.emptyList();
		List<FigureAsset> safeFigures =
			figures != null ? figures : Collections.emptyList();
		List<String> safeFormulaPages =
			formulaPages != null ? formulaPages : Collections.emptyList();

		// 1) 섹션별 tables, figures 매핑
		// CSV 없이 이미지만 있는 표는 AI 요청에서 제외 (AI는 CSV만 받음)
		Map<Integer, List<String>> tablesBySection = safeTables.stream()
			.filter(t -> t.getTablePath() != null && !t.getTablePath().isBlank())
			.collect(Collectors.groupingBy(
				TableAsset::getSectionOrder,
				Collectors.mapping(TableAsset::getTablePath, Collectors.toList())
			));

		Map<Integer, List<String>> figuresBySection = safeFigures.stream()
			.collect(Collectors.groupingBy(
				FigureAsset::getSectionOrder,
				Collectors.mapping(FigureAsset::getImagePath, Collectors.toList())
			));

		// 2) 섹션별 payload 만들기
		List<AiSectionRequest> sectionPayloads = safeSections.stream()
			.map(sec -> {
				int sectionId = sec.getSectionOrder();

				List<String> sectionTables =
					tablesBySection.getOrDefault(sectionId, Collections.emptyList());
				List<String> sectionFigures =
					figuresBySection.getOrDefault(sectionId, Collections.emptyList());

				return AiSectionRequest.builder()
					.sectionId(sectionId)              // JSON: section_id
					.sectionTitle(sec.getTitle())      // JSON: section_title
					.text(sec.getContent())            // JSON: text
					.tables(sectionTables)             // JSON: tables
					.figures(sectionFigures)           // JSON: figures
					.build();
			})
			.toList();

		// 3) 최종 요청 DTO
		return AiRequestDto.builder()
			.paperId(paperId)
			.paperTitle(paperTitle)
			.tableOfContents(tableOfContents)
			.formulaPages(safeFormulaPages)
			.sections(sectionPayloads)
			.build();
	}
}