package dddan.paper_summary.arxiv.service;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;

class ArxivIdExtractorTest {

	@ParameterizedTest(name = "{0} → {1}")
	@DisplayName("다양한 arXiv 주소 형식에서 ID를 추출한다")
	@CsvSource({
		"https://arxiv.org/abs/1706.03762, 1706.03762",
		"https://arxiv.org/abs/1706.03762v7, 1706.03762v7",
		"https://arxiv.org/abs/1706.03762/, 1706.03762",
		"https://arxiv.org/abs/1706.03762?context=cs, 1706.03762",
		"https://arxiv.org/pdf/1706.03762.pdf, 1706.03762",
		"http://arxiv.org/pdf/1706.03762v7, 1706.03762v7",
		"https://export.arxiv.org/abs/2101.00001, 2101.00001",
		"https://arxiv.org/abs/hep-th/9711200, hep-th/9711200",
		"https://arxiv.org/abs/math.GT/0309136v2, math.GT/0309136v2",
		"https://arxiv.org/html/1706.03762v7, 1706.03762v7",
		"https://arxiv.org/html/1706.03762v7/, 1706.03762v7",
		"arXiv:1706.03762, 1706.03762",
		"arxiv: 1706.03762v7, 1706.03762v7",
		"arXiv:hep-th/9711200, hep-th/9711200",
		"arXiv:1706.03762v7 [cs.CL], 1706.03762v7",
		"'arXiv:1706.03762v7  [cs.CL] 6 Dec 2017', 1706.03762v7",
		"1706.03762, 1706.03762",
		"hep-th/9711200, hep-th/9711200"
	})
	void extractsId(String input, String expected) {
		assertEquals(Optional.of(expected), ArxivIdExtractor.extract(input));
	}

	@ParameterizedTest
	@DisplayName("arXiv가 아니거나 ID 형식이 아니면 빈 값을 반환한다")
	@ValueSource(strings = {
		"",
		"https://example.com/abs/1706.03762",
		"https://arxiv.org/abs/",
		"https://arxiv.org/abs/not-an-id",
		"https://arxiv.org/html/",
		"arXiv:",
		"attention is all you need"
	})
	void rejectsInvalid(String input) {
		assertEquals(Optional.empty(), ArxivIdExtractor.extract(input));
	}
}