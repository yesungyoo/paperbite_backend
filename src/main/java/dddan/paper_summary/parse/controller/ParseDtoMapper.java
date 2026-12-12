package dddan.paper_summary.parse.controller;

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
			return ParseResponseDto.builder().paperId(null).build();
		}
		return ParseResponseDto.builder()
			.paperId(result.getPaperId() != null ? result.getPaperId().toString() : null)
			.storageKey(result.getStorageKey())
			.text(toTextDto(result.getText()))
			.sections(toSectionDtos(result.getSections()))
			.tables(toTableDtos(result.getTables()))
			.figures(toFigureDtos(result.getFigures()))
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
					.build();
			})
			.toList();
	}
}