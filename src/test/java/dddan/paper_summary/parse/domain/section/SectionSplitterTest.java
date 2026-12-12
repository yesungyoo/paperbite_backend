package dddan.paper_summary.parse.domain.section;

import dddan.paper_summary.parse.domain.model.SectionAsset;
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
}