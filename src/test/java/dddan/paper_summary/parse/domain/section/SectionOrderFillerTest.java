package dddan.paper_summary.parse.domain.section;

import dddan.paper_summary.parse.domain.model.FigureAsset;
import dddan.paper_summary.parse.domain.model.SectionAsset;
import dddan.paper_summary.parse.domain.model.TableAsset;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

class SectionOrderFillerTest {

	private static SectionAsset section(int order, int startPage, String content) {
		return SectionAsset.builder().sectionOrder(order).title(order + " Title").startPage(startPage).content(content).build();
	}

	private static int sectionOfFigure(List<SectionAsset> sections, int page, String caption) {
		FigureAsset figure = FigureAsset.builder().pageNumber(page).imagePath("f" + page).caption(caption).build();
		return SectionOrderFiller.fill(sections, List.of(), List.of(figure)).getFigures().get(0).getSectionOrder();
	}

	private static int sectionOfTable(List<SectionAsset> sections, int page, String caption) {
		TableAsset table = TableAsset.builder().pageNumber(page).tablePath("t" + page).caption(caption).build();
		return SectionOrderFiller.fill(sections, List.of(table), List.of()).getTables().get(0).getSectionOrder();
	}

	@Test
	@DisplayName("섹션 시작 페이지가 아니면 그 페이지에 진행 중인 섹션에 귀속한다")
	void mapsToOngoingSection() {
		List<SectionAsset> sections = List.of(section(1, 2, ""), section(2, 4, ""), section(3, 7, ""));

		assertEquals(1, sectionOfFigure(sections, 3, null));
		assertEquals(3, sectionOfFigure(sections, 9, null));
	}

	@Test
	@DisplayName("섹션 시작 페이지의 표는 본문에서 그 표를 언급한 섹션에 귀속한다")
	void startPageAssetFollowsMention() {
		List<SectionAsset> sections = List.of(
			section(1, 2, "Results on SQuAD are shown in Table 2."),
			section(2, 5, "We study ablations."));

		// 5쪽에서 2번 섹션이 시작하지만, Table 2는 1번 섹션이 언급
		assertEquals(1, sectionOfTable(sections, 5, "Table 2"));
	}

	@Test
	@DisplayName("여러 번호를 함께 언급한 경우(Tables 1 and 2)도 언급으로 본다")
	void recognizesListedMention() {
		List<SectionAsset> sections = List.of(
			section(1, 2, "nothing here"),
			section(2, 5, "Tables 1 and 2 compare the models."));

		assertEquals(2, sectionOfTable(sections, 5, "Table 2"));
	}

	@Test
	@DisplayName("언급이 없으면 캡션 줄이 들어 있는 섹션에 귀속한다 (캡션 줄 자체는 언급으로 보지 않음)")
	void fallsBackToCaptionLine() {
		List<SectionAsset> sections = List.of(
			section(1, 2, "text\nFigure 3.16: Example of an article.\nmore text"),
			section(2, 9, "next section text"));

		assertEquals(1, sectionOfFigure(sections, 9, "Figure 3.16"));
	}

	@Test
	@DisplayName("Table 2 언급이 Table 21·Table 2.1과 섞이지 않는다")
	void doesNotConfuseSimilarNumbers() {
		List<SectionAsset> sections = List.of(
			section(1, 2, "See Table 21 and Table 2.1 for details."),
			section(2, 5, "Table 2 shows the results."));

		assertEquals(2, sectionOfTable(sections, 5, "Table 2"));
	}

	@Test
	@DisplayName("언급도 캡션 줄도 없으면 그 페이지에서 마지막으로 시작한 섹션")
	void fallsBackToLastStartedSection() {
		List<SectionAsset> sections = List.of(section(1, 2, ""), section(2, 5, ""), section(3, 5, ""));

		assertEquals(3, sectionOfFigure(sections, 5, "Figure 1"));
		assertEquals(3, sectionOfFigure(sections, 5, null));
	}

	@Test
	@DisplayName("첫 섹션 시작 전 페이지의 자산은 첫 섹션에 귀속한다")
	void mapsAssetBeforeFirstSectionToFirstSection() {
		assertEquals(1, sectionOfFigure(List.of(section(1, 2, ""), section(2, 4, "")), 1, null));
	}

	@Test
	@DisplayName("섹션 시작 페이지가 없거나 페이지 정보가 없으면 1번 섹션에 귀속한다")
	void mapsToSectionOneWhenUnknown() {
		assertEquals(1, sectionOfFigure(List.of(), 5, null));
		assertEquals(1, sectionOfFigure(List.of(section(1, 2, ""), section(2, 4, "")), 0, null));
	}
}
