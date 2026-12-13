package dddan.paper_summary.parse.domain.section;

import dddan.paper_summary.parse.domain.layout.Box;
import dddan.paper_summary.parse.domain.layout.DocumentLayout;
import dddan.paper_summary.parse.domain.layout.PageLayout;
import dddan.paper_summary.parse.domain.layout.TextLine;
import dddan.paper_summary.parse.domain.layout.TextStyle;
import dddan.paper_summary.parse.domain.section.SectionHeadings.Heading;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;

/**
 * 글자 모양으로 섹션 제목 줄 찾기
 */
class SectionHeadingsTest {

	private static final TextStyle BODY = new TextStyle(10f, false);
	private static final TextStyle HEADING = new TextStyle(12f, true);
	private static final TextStyle FIGURE_BOLD = new TextStyle(14f, true);
	private static final TextStyle LIST_BOLD = new TextStyle(10f, true);

	@Test
	@DisplayName("번호가 1부터 가장 길게 이어지는 글자 모양을 섹션 제목으로 고른다")
	void picksStyleWithLongestNumberChain() {
		DocumentLayout layout = layout(
			page(1,
				line("1 Introduction", HEADING),
				line("1. Resize image.", FIGURE_BOLD),        // 그림 속 단계
				line("2. Run convolutional network.", FIGURE_BOLD),
				body(40)),
			page(2,
				line("2 Method", HEADING),
				line("1. The cost is modest", LIST_BOLD),     // 번호 목록
				line("2. We have seen evidence", LIST_BOLD),
				body(40)),
			page(3,
				line("3 Experiments", HEADING),
				body(40)));

		List<Heading> headings = SectionHeadings.find(layout);

		assertEquals(List.of(1, 2, 3), headings.stream().map(Heading::number).toList());
		assertEquals("3experiments", headings.get(2).key());
	}

	@Test
	@DisplayName("1이 다시 나오면 앞의 줄은 목차로 보고 뒤의 줄을 쓴다")
	void restartsAfterTableOfContents() {
		DocumentLayout layout = layout(
			page(1,
				line("1 Introduction", HEADING),           // 목차
				line("2 Method", HEADING),
				body(40)),
			page(2,
				line("1 Introduction", HEADING),
				body(40)),
			page(3,
				line("2 Method", HEADING),
				body(40)));

		List<Heading> headings = SectionHeadings.find(layout);

		assertEquals(List.of(2, 3), headings.stream().map(Heading::pageNumber).toList());
	}

	@Test
	@DisplayName("본문과 같은 모양의 번호 줄만 있으면 찾지 못한 것으로 본다")
	void emptyWithoutStyledHeadings() {
		DocumentLayout layout = layout(
			page(1, line("1 Introduction", BODY), line("2 Method", BODY), body(40)));

		assertTrue(SectionHeadings.find(layout).isEmpty());
	}

	@Test
	@DisplayName("참고문헌이 오른쪽 단 위에 있어도 같은 페이지 왼쪽 단의 제목은 찾는다")
	void keepsHeadingOnReferencesPage() {
		List<PageLayout> pages = List.of(
			page(1, line("1 Introduction", HEADING), body(40)),
			page(2, line("2 Conclusion", HEADING, 300), body(40)));
		DocumentLayout layout = new DocumentLayout(pages, Optional.of(new DocumentLayout.Position(2, 70)));

		assertEquals(2, SectionHeadings.find(layout).size());
	}

	@Test
	@DisplayName("두 줄 제목이 잘린 줄도 번호와 앞부분이 같으면 같은 제목으로 본다")
	void matchesTruncatedTitle() {
		Heading heading = new Heading(2, 2, "2towards");

		assertTrue(SectionHeadings.matches(heading, 2, "2 Towards Reducing Internal"));
		assertFalse(SectionHeadings.matches(heading, 3, "2 Towards Reducing Internal"));
		assertFalse(SectionHeadings.matches(heading, 2, "2 http://commoncrawl.org"));
	}

	// ---------- 데이터 ----------

	private static DocumentLayout layout(PageLayout... pages) {
		return new DocumentLayout(List.of(pages), Optional.empty());
	}

	private static PageLayout page(int number, TextLine... lines) {
		List<TextLine> withPage = new ArrayList<>();
		for (TextLine l : lines) withPage.add(new TextLine(number, l.text(), l.box(), l.style()));
		return new PageLayout(number, 612, 792, withPage, List.of(), List.of());
	}

	private static TextLine line(String text, TextStyle style) {
		return line(text, style, 100);
	}

	private static TextLine line(String text, TextStyle style, float top) {
		return new TextLine(0, text, new Box(50, top, 300, top + 10), style);
	}

	/** 본문 글자 크기를 정하는 긴 본문 줄 */
	private static TextLine body(int length) {
		return line("x".repeat(length) + " body text", BODY, 400);
	}
}
