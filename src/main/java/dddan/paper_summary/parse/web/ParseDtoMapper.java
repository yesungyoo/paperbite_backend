package dddan.paper_summary.parse.web;

import dddan.paper_summary.parse.domain.model.*;
import dddan.paper_summary.parse.dto.*;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.stream.IntStream;

/**
 * Parse 도메인 결과(ParseResult)를
 * API 응답용 DTO(ParseResponseDto)로 변환하는 매퍼 클래스
 */
@Component
public class ParseDtoMapper {

	public ParseResponseDto toResponseDto(ParseResult result) {
		if (result == null) {
			return ParseResponseDto.builder().build();
		}
		return ParseResponseDto.builder()
			.storageKey(result.getStorageKey())
			.text(toTextDto(result.getText()))
			.sections(toSectionDtos(result.getSections()))
			.tables(toTableDtos(result.getTables()))
			.figures(toFigureDtos(result.getFigures()))
			.formulaPages(toFormulaPageDtos(result.getFormulaPages()))
			.build();
	}

	private TextResultDto toTextDto(TextAsset text) {
		if (text == null) return null;
		return TextResultDto.builder()
			.fullText(text.getFullText())
			.pageCount(text.getPageCount())
			.build();
	}

	private List<SectionResultDto> toSectionDtos(List<SectionAsset> sections) {
		if (sections == null) return List.of();
		return sections.stream()
			.map(s -> SectionResultDto.builder()
				.sectionOrder(s.getSectionOrder())
				.title(s.getTitle())
				.content(s.getContent())
				.build())
			.toList();
	}

	private List<TableResultDto> toTableDtos(List<TableAsset> tables) {
		if (tables == null) return List.of();
		return IntStream.range(0, tables.size())
			.mapToObj(i -> {
				TableAsset t = tables.get(i);
				return TableResultDto.builder()
					.index(i)
					.sectionOrder(t.getSectionOrder())
					.tablePath(t.getTablePath() != null ? t.getTablePath() : "")
					.imagePath(t.getImagePath())
					.caption(t.getCaption())
					.subTables(t.getSubTables().stream().map(ParseDtoMapper::toSubTableDto).toList())
					.build();
			})
			.toList();
	}

	private List<FigureResultDto> toFigureDtos(List<FigureAsset> figures) {
		if (figures == null) return List.of();
		return IntStream.range(0, figures.size())
			.mapToObj(i -> {
				FigureAsset f = figures.get(i);
				return FigureResultDto.builder()
					.index(i)
					.sectionOrder(f.getSectionOrder())
					.imagePath(f.getImagePath())
					.caption(f.getCaption())
					.build();
			})
			.toList();
	}

	/**
	 * 수식 페이지는 AI 요청(formula_pages)에 보낸 순서 그대로 order를 매긴다. (1부터)
	 * → AI 결과의 page 값(전송 순서)을 실제 페이지 번호로 바꿀 때 사용
	 */
	private List<FormulaPageResultDto> toFormulaPageDtos(List<PageImageAsset> pages) {
		if (pages == null) return List.of();
		return IntStream.range(0, pages.size())
			.mapToObj(i -> {
				PageImageAsset p = pages.get(i);
				return FormulaPageResultDto.builder()
					.order(i + 1)
					.pageNumber(p.getPageNumber())
					.imagePath(p.getImagePath())
					.build();
			})
			.toList();
	}

	private static SubTableResultDto toSubTableDto(SubTableAsset s) {
		return new SubTableResultDto(s.label(), s.description(), s.tablePath(), s.imagePath(), s.descriptionPath());
	}
}
