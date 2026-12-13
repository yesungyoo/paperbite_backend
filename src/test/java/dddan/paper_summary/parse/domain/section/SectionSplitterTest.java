package dddan.paper_summary.parse.domain.section;

import dddan.paper_summary.parse.domain.model.SectionAsset;
import dddan.paper_summary.parse.domain.section.SectionHeadings.Heading;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class SectionSplitterTest {

	@Test
	@DisplayName("번호 헤더로 섹션을 나눈다")
	void splitsByNumberedHeaders() {
		String text = String.join("\n",
			"Title of Paper",
			"1 Introduction",
			"intro body",
			"2 Method",
			"method body");

		List<SectionAsset> sections = SectionSplitter.split(null, text);

		assertEquals(2, sections.size());
		assertEquals("1 Introduction", sections.get(0).getTitle());
		assertEquals("2 Method", sections.get(1).getTitle());
		assertEquals("intro body", sections.get(0).getContent());
	}

	@Test
	@DisplayName("헤더 필터에 걸린 숫자 시작 줄은 본문에 남는다")
	void keepsFilteredNumericLinesInBody() {
		String text = String.join("\n",
			"1 Introduction",
			"first line",
			"2014 was a year of tests",                    // 번호가 너무 큼
			"100 samples were collected",                  // 번호 상한 이상
			"3 people, who came from different places",    // 쉼표가 있는 긴 문장
			"16 32 32 4.91",                               // 표 숫자 행
			"2 layers 27.94 27.88",                        // 숫자 단어 포함
			"2 Method",
			"method body");

		List<SectionAsset> sections = SectionSplitter.split(null, text);

		assertEquals(2, sections.size());
		String intro = sections.get(0).getContent();
		assertTrue(intro.contains("2014 was a year of tests"));
		assertTrue(intro.contains("100 samples were collected"));
		assertTrue(intro.contains("3 people, who came from different places"));
		assertTrue(intro.contains("16 32 32 4.91"));
		assertTrue(intro.contains("2 layers 27.94 27.88"));
	}

	@Test
	@DisplayName("번호 헤더가 없으면 전체를 하나의 섹션으로 반환한다")
	void returnsFullTextWhenNoHeader() {
		List<SectionAsset> sections = SectionSplitter.split(null, "Introduction\nbody only");

		assertEquals(1, sections.size());
		assertEquals("FULL_TEXT", sections.get(0).getTitle());
	}

	@Test
	@DisplayName("페이지별로 나누면 헤더가 있는 페이지를 시작 페이지로 기록한다")
	void recordsStartPageOfEachSection() {
		List<SectionAsset> sections = SectionSplitter.split(null, List.of(
			"Title\nAbstract\nsome abstract",
			"1 Introduction\nintro body\n2014 was a year of tests",
			"more intro",
			"2 Method\nmethod body"
		));

		assertEquals(2, sections.size());
		assertEquals(2, sections.get(0).getStartPage());
		assertEquals(4, sections.get(1).getStartPage());
		assertTrue(sections.get(0).getContent().contains("2014 was a year of tests"));
		assertTrue(sections.get(0).getContent().contains("more intro"));
	}

	@Test
	@DisplayName("텍스트가 비어도 1번 FULL_TEXT 섹션을 만든다")
	void createsFullTextSectionForEmptyText() {
		List<SectionAsset> sections = SectionSplitter.split(null, List.of("", ""));

		assertEquals(1, sections.size());
		assertEquals(1, sections.get(0).getSectionOrder());
		assertEquals("FULL_TEXT", sections.get(0).getTitle());
		assertEquals(1, sections.get(0).getStartPage());
	}

	@Test
	@DisplayName("본문 안에서 abstract로 시작하는 줄이 있어도 본문이 사라지지 않는다")
	void keepsBodyLineStartingWithAbstract() {
		String text = String.join("\n",
			"1 Introduction",
			"We map each program to an",
			"abstract syntax tree and then",
			"train the model on these trees.",
			"This sentence should be kept.",
			"2 Method",
			"method body");

		List<SectionAsset> sections = SectionSplitter.split(null, text);

		assertEquals(2, sections.size());
		String intro = sections.get(0).getContent();
		assertTrue(intro.contains("abstract syntax tree and then"));
		assertTrue(intro.contains("This sentence should be kept."));
	}

	@Test
	@DisplayName("본문 안의 Contents 단독 줄로 본문이 사라지지 않는다")
	void keepsBodyAfterContentsLine() {
		String text = String.join("\n",
			"1 Introduction",
			"first line",
			"Contents",
			"kept line",
			"2 Method",
			"method body");

		List<SectionAsset> sections = SectionSplitter.split(null, text);

		assertEquals(2, sections.size());
		assertTrue(sections.get(0).getContent().contains("kept line"));
	}

	@Test
	@DisplayName("첫 번호 헤더 전 텍스트(표지·Abstract·목차)는 버린다")
	void dropsTextBeforeFirstHeader() {
		String text = String.join("\n",
			"Paper Title",
			"Abstract\u2014We propose a model.",
			"It improves results by 2 points.",
			"Contents",
			"Introduction",
			"1 Introduction",
			"intro body");

		List<SectionAsset> sections = SectionSplitter.split(null, text);

		assertEquals(1, sections.size());
		assertEquals("1 Introduction", sections.get(0).getTitle());
		assertEquals("intro body", sections.get(0).getContent());
	}

	@Test
	@DisplayName("제목 줄이 있으면 번호로 시작하는 본문 줄·각주·알고리즘 단계는 헤더로 보지 않는다")
	void acceptsOnlyStyledHeadings() {
		List<Heading> headings = List.of(
			new Heading(1, 1, "1introduction"),
			new Heading(2, 2, "2biastoxicityandmisinformation"));

		List<SectionAsset> sections = SectionSplitter.split(null, List.of(
			"1 Introduction\nintro body\n2 http://commoncrawl.org\n4 If we only scale width",
			"5 end for\n2 Bias, Toxicity and Misinformation\nbias body"
		), headings);

		assertEquals(2, sections.size());
		assertEquals("1 Introduction", sections.get(0).getTitle());
		assertEquals("2 Bias, Toxicity and Misinformation", sections.get(1).getTitle());   // 쉼표 있는 긴 제목
		assertTrue(sections.get(0).getContent().contains("2 http://commoncrawl.org"));
		assertTrue(sections.get(0).getContent().contains("5 end for"));
	}

	@Test
	@DisplayName("제목 줄로 섹션을 하나도 못 나누면 글자 규칙으로 나눈다")
	void fallsBackWhenHeadingsDoNotMatch() {
		List<Heading> headings = List.of(new Heading(9, 1, "1somethingelse"), new Heading(9, 2, "2other"));

		List<SectionAsset> sections = SectionSplitter.split(null, List.of(
			"1 Introduction\nintro body\n2 Method\nmethod body"
		), headings);

		assertEquals(2, sections.size());
		assertEquals("2 Method", sections.get(1).getTitle());
	}
}
