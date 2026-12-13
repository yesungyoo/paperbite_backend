package dddan.paper_summary.arxiv.service;

import dddan.paper_summary.arxiv.dto.ArxivPaperDto;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class ArxivResponseParserTest {

	private static final String FEED = """
            <feed xmlns="http://www.w3.org/2005/Atom">
              <entry>
                <id>http://arxiv.org/abs/1706.03762v7</id>
                <updated>2023-08-02T00:41:18Z</updated>
                <published>2017-06-12T17:57:34Z</published>
                <title>Attention Is All You Need</title>
                <summary>abstract</summary>
                <author><name>Ashish Vaswani</name></author>
                <link title="pdf" href="http://arxiv.org/pdf/1706.03762v7" rel="related" type="application/pdf"/>
              </entry>
              <entry>
                <id>http://arxiv.org/abs/hep-th/9711200v3</id>
                <updated></updated>
                <published></published>
                <title>Old Style Paper</title>
                <summary>abstract</summary>
              </entry>
              <entry>
                <id>http://arxiv.org/api/errors#incorrect_id_format_for_9999.99999</id>
                <title>Error</title>
              </entry>
            </feed>
            """;

	@Test
	@DisplayName("정상 항목을 변환하고 오류 항목은 제외한다")
	void parsesEntriesAndSkipsErrorEntry() {
		List<ArxivPaperDto> papers = ArxivResponseParser.parse(FEED);

		assertEquals(2, papers.size());

		ArxivPaperDto first = papers.get(0);
		assertEquals("1706.03762v7", first.getArxivId());
		assertEquals("Attention Is All You Need", first.getTitle());
		assertEquals(List.of("Ashish Vaswani"), first.getAuthors());
		assertEquals("https://arxiv.org/pdf/1706.03762v7.pdf", first.getPdfUrl());
		assertEquals(LocalDate.of(2017, 6, 12), first.getPublishedDate());
	}

	@Test
	@DisplayName("날짜가 비어 있어도 항목을 버리지 않고 날짜만 null로 둔다")
	void keepsEntryWithBlankDate() {
		ArxivPaperDto old = ArxivResponseParser.parse(FEED).get(1);

		assertEquals("hep-th/9711200v3", old.getArxivId());
		assertNull(old.getPublishedDate());
		assertEquals("https://arxiv.org/pdf/hep-th/9711200v3.pdf", old.getPdfUrl());
	}

	@Test
	@DisplayName("읽을 수 없는 XML이나 DOCTYPE이 있으면 예외를 던진다")
	void rejectsBrokenXmlAndDoctype() {
		assertThrows(IllegalArgumentException.class, () -> ArxivResponseParser.parse("<feed"));
		assertThrows(IllegalArgumentException.class, () -> ArxivResponseParser.parse(
			"<!DOCTYPE feed [<!ENTITY x SYSTEM \"file:///etc/passwd\">]><feed>&x;</feed>"));
	}
}