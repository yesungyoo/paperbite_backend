package dddan.paper_summary.parse.domain.layout;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;

/**
 * 머리말 구분선 찾기
 */
class PageHeaderTest {

	/** 머리말 글자(top 40)와 가로선(y 56)이 있는 페이지 */
	private static PageLayout page(int number, boolean rule, boolean text) {
		List<TextLine> lines = new ArrayList<>();
		List<Graphic> graphics = new ArrayList<>();
		if (text) lines.add(new TextLine(number, "Paper Title", new Box(200, 40, 400, 48)));
		if (rule) graphics.add(new Graphic(number, GraphicKind.LINE, new Box(72, 56, 540, 56)));
		lines.add(new TextLine(number, "Body text", new Box(72, 100, 540, 108)));
		return new PageLayout(number, 612, 792, lines, List.of(), graphics);
	}

	private static Map<Integer, Float> tops(PageLayout... pages) {
		return PageHeader.contentTops(new DocumentLayout(List.of(pages), Optional.empty()));
	}

	@Test
	@DisplayName("여러 페이지 같은 높이에 반복되는 머리말 구분선 아래를 본문 시작으로 본다")
	void findsRepeatedRule() {
		Map<Integer, Float> tops = tops(page(1, false, false), page(2, true, true), page(3, true, true), page(4, true, true));

		assertEquals(Map.of(2, 56.5f, 3, 56.5f, 4, 56.5f), tops);
	}

	@Test
	@DisplayName("반복이 적거나 절반 미만 페이지에만 있으면 머리말로 보지 않는다")
	void ignoresRareRule() {
		assertTrue(tops(page(1, true, true), page(2, true, true), page(3, false, false)).isEmpty());
		assertTrue(tops(page(1, true, true), page(2, true, true), page(3, true, true),
			page(4, false, false), page(5, false, false), page(6, false, false), page(7, false, false)).isEmpty());
	}

	@Test
	@DisplayName("위에 글자가 없는 가로선(글 상자 테두리)은 머리말로 보지 않는다")
	void ignoresRuleWithoutText() {
		assertTrue(tops(page(1, true, false), page(2, true, false), page(3, true, false)).isEmpty());
	}
}
