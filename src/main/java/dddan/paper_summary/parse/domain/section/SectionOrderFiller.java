package dddan.paper_summary.parse.domain.section;

import dddan.paper_summary.parse.domain.model.FigureAsset;
import dddan.paper_summary.parse.domain.model.SectionAsset;
import dddan.paper_summary.parse.domain.model.TableAsset;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.regex.Pattern;

/**
 * 표·그림에 소속 섹션(sectionOrder)을 채운다.
 * 규칙:
 * - 자산 페이지에 걸친 섹션을 후보로 본다.
 *   (그 페이지 시작 시점에 진행 중인 섹션 + 그 페이지에서 시작하는 섹션)
 * - 후보가 하나면 그 섹션. 섹션 시작 페이지가 아니면 항상 이 경우다.
 * - 후보가 여럿이면(섹션 시작 페이지의 표·그림), 캡션 이름("Table 2")으로 정한다.
 *   1) 본문에서 자산을 언급한 후보 섹션 ("as shown in Table 2")
 *   2) 없으면 캡션 줄이 들어 있는 후보 섹션
 *   3) 둘 다 없거나 캡션이 없으면 그 페이지에서 마지막으로 시작한 섹션
 * - 첫 섹션 시작 전 페이지의 자산은 첫 섹션, 섹션 시작 페이지를 모르거나 페이지 정보가 없으면 1번 섹션에 귀속한다.
 *   (섹션 0은 존재하지 않으므로, 0을 주면 AI 요청에서 해당 자산이 빠진다)
 * 전제:
 * - pageNumber, startPage는 1부터
 */
public final class SectionOrderFiller {

	/** 섹션을 정할 수 없을 때 귀속할 섹션 (SectionSplitter는 항상 1번부터 섹션을 만든다) */
	private static final int DEFAULT_SECTION = 1;

	private SectionOrderFiller() {}

	/**
	 * Table/Figure에 sectionOrder를 채운 새 리스트를 반환한다. (원본은 바꾸지 않음)
	 *
	 * @param sections 섹션 (sectionOrder, startPage, content 사용)
	 * @param tables   추출된 tables (pageNumber는 채워져 있어야 함)
	 * @param figures  추출된 figures (pageNumber는 채워져 있어야 함)
	 */
	public static Result fill(List<SectionAsset> sections, List<TableAsset> tables, List<FigureAsset> figures) {
		List<SectionAsset> usable = (sections == null) ? List.of()
			: sections.stream()
			.filter(s -> s.getSectionOrder() > 0 && s.getStartPage() > 0)
			.sorted(Comparator.comparingInt(SectionAsset::getSectionOrder))
			.toList();

		List<TableAsset> mappedTables = (tables == null) ? List.of()
			: tables.stream()
			.map(t -> copyWithSectionOrder(t, resolve(usable, t.getPageNumber(), t.getCaption())))
			.toList();

		List<FigureAsset> mappedFigures = (figures == null) ? List.of()
			: figures.stream()
			.map(f -> copyWithSectionOrder(f, resolve(usable, f.getPageNumber(), f.getCaption())))
			.toList();

		return new Result(mappedTables, mappedFigures);
	}

	/** 결과 래퍼 */
	public static final class Result {
		private final List<TableAsset> tables;
		private final List<FigureAsset> figures;

		public Result(List<TableAsset> tables, List<FigureAsset> figures) {
			this.tables = tables;
			this.figures = figures;
		}

		public List<TableAsset> getTables() { return tables; }
		public List<FigureAsset> getFigures() { return figures; }
	}

	// -----------------------------
	// 핵심 매핑 로직
	// -----------------------------

	private static int resolve(List<SectionAsset> sections, int assetPage, String caption) {
		if (sections.isEmpty() || assetPage <= 0) return DEFAULT_SECTION;

		List<SectionAsset> candidates = candidates(sections, assetPage);
		if (candidates.isEmpty()) return sections.get(0).getSectionOrder();   // 첫 섹션 시작 전 페이지
		if (candidates.size() == 1 || caption == null) return last(candidates);

		CaptionName name = CaptionName.parse(caption);
		if (name == null) return last(candidates);

		for (SectionAsset s : candidates) {
			if (name.isMentionedIn(s.getContent())) return s.getSectionOrder();
		}
		for (SectionAsset s : candidates) {
			if (name.hasCaptionLineIn(s.getContent())) return s.getSectionOrder();
		}
		return last(candidates);
	}

	/** 자산 페이지에 걸친 섹션: 페이지 시작 시점에 진행 중인 섹션 + 그 페이지에서 시작하는 섹션 (섹션 순서대로) */
	private static List<SectionAsset> candidates(List<SectionAsset> sections, int page) {
		SectionAsset ongoing = null;
		List<SectionAsset> startingHere = new ArrayList<>();
		for (SectionAsset s : sections) {
			if (s.getStartPage() < page) ongoing = s;
			else if (s.getStartPage() == page) startingHere.add(s);
		}
		List<SectionAsset> result = new ArrayList<>();
		if (ongoing != null) result.add(ongoing);
		result.addAll(startingHere);
		return result;
	}

	private static int last(List<SectionAsset> candidates) {
		return candidates.get(candidates.size() - 1).getSectionOrder();
	}

	/**
	 * 캡션 이름 ("Table 2", "Figure 3.16")으로 본문 언급·캡션 줄을 찾는다.
	 */
	record CaptionName(boolean table, String label) {

		static CaptionName parse(String caption) {
			String[] parts = caption.trim().split("\\s+", 2);
			if (parts.length != 2) return null;
			return new CaptionName(parts[0].equalsIgnoreCase("Table"), parts[1]);
		}

		private String kindWords() {
			return table ? "(?:Tables?|TABLES?)" : "(?:Figures?|FIGURES?|Figs?\\.)";
		}

		/** 줄 시작이 이 캡션 ("Table 2:", "Figure 3.16.") */
		private Pattern captionLine() {
			return Pattern.compile("^\\s*" + kindWords() + "\\s*" + Pattern.quote(label) + "\\s*[:.](?:\\s|$)");
		}

		/** 본문 언급 ("Table 2", "Tables 1 and 2", "Figs. 3, 4") */
		private Pattern mention() {
			String other = "(?:[A-Z]\\.)?\\d+(?:\\.\\d+)?";
			return Pattern.compile("(?<![A-Za-z])" + kindWords() + "\\s*(?:" + other + "\\s*(?:,|and|&|-|–)\\s*)*"
				+ Pattern.quote(label) + "(?![0-9]|\\.[0-9])");
		}

		boolean isMentionedIn(String content) {
			if (content == null) return false;
			Pattern captionLine = captionLine();
			Pattern mention = mention();
			for (String line : content.split("\\R")) {
				if (captionLine.matcher(line).find()) continue;   // 캡션 줄 자체는 언급이 아님
				if (mention.matcher(line).find()) return true;
			}
			return false;
		}

		boolean hasCaptionLineIn(String content) {
			if (content == null) return false;
			Pattern captionLine = captionLine();
			for (String line : content.split("\\R")) {
				if (captionLine.matcher(line).find()) return true;
			}
			return false;
		}
	}

	// -----------------------------
	// sectionOrder만 바꾼 새 Asset 생성 (원본은 변경하지 않음)
	// -----------------------------

	private static TableAsset copyWithSectionOrder(TableAsset t, int sectionOrder) {
		if (t == null) return null;

		return TableAsset.builder()
			.paperId(t.getPaperId())
			.pageNumber(t.getPageNumber())
			.sectionOrder(sectionOrder)
			.tablePath(t.getTablePath())
			.imagePath(t.getImagePath())
			.caption(t.getCaption())
			.region(t.getRegion())
            .subTables(t.getSubTables())
			.build();
	}

	private static FigureAsset copyWithSectionOrder(FigureAsset f, int sectionOrder) {
		if (f == null) return null;

		return FigureAsset.builder()
			.paperId(f.getPaperId())
			.pageNumber(f.getPageNumber())
			.sectionOrder(sectionOrder)
			.imagePath(f.getImagePath())
			.caption(f.getCaption())
			.build();
	}
}
