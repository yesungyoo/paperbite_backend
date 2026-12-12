package dddan.paper_summary.parse.domain.section;

import dddan.paper_summary.parse.domain.model.FigureAsset;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;

class SectionOrderFillerTest {

	private static FigureAsset figureOnPage(int page) {
		return FigureAsset.builder().pageNumber(page).imagePath("f" + page).build();
	}

	private static int sectionOf(Map<Integer, Integer> startPageMap, int page) {
		return SectionOrderFiller.fill(startPageMap, List.of(), List.of(figureOnPage(page)))
			.getFigures().get(0).getSectionOrder();
	}

	@Test
	@DisplayName("자산 페이지 이전에 시작한 가장 최근 섹션에 귀속한다")
	void mapsToLatestStartedSection() {
		// 섹션 1: 2페이지, 섹션 2: 4페이지, 섹션 3: 7페이지
		Map<Integer, Integer> map = Map.of(1, 2, 2, 4, 3, 7);

		assertEquals(1, sectionOf(map, 3));
		assertEquals(2, sectionOf(map, 4));
		assertEquals(3, sectionOf(map, 9));
	}

	@Test
	@DisplayName("첫 섹션 시작 전 페이지의 자산은 첫 섹션에 귀속한다")
	void mapsAssetBeforeFirstSectionToFirstSection() {
		Map<Integer, Integer> map = Map.of(1, 2, 2, 4);

		assertEquals(1, sectionOf(map, 1));
	}

	@Test
	@DisplayName("섹션 시작 페이지가 없으면 1번 섹션에 귀속한다")
	void mapsToSectionOneWhenNoStartPages() {
		assertEquals(1, sectionOf(Map.of(), 5));
	}

	@Test
	@DisplayName("페이지 정보가 없으면 1번 섹션에 귀속한다")
	void mapsToSectionOneWhenPageUnknown() {
		Map<Integer, Integer> map = Map.of(1, 2, 2, 4);

		assertEquals(1, sectionOf(map, 0));
	}
}