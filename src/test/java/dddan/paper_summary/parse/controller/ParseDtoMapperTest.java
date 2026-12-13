package dddan.paper_summary.parse.controller;

import dddan.paper_summary.parse.domain.model.PageImageAsset;
import dddan.paper_summary.parse.domain.model.ParseResult;
import dddan.paper_summary.parse.dto.FormulaPageResultDto;
import dddan.paper_summary.parse.dto.ParseResponseDto;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

class ParseDtoMapperTest {

	@Test
	@DisplayName("수식 페이지에 전송 순서(order)와 실제 페이지 번호를 함께 담는다")
	void mapsFormulaPagesWithOrderAndPageNumber() {
		ParseResult result = ParseResult.success(null, "key-1", null, List.of(), List.of(), List.of(),
			List.of(
				PageImageAsset.builder().pageNumber(2).imagePath("papers/key-1/pages/page-002.png").build(),
				PageImageAsset.builder().pageNumber(5).imagePath("papers/key-1/pages/page-005.png").build()
			));

		ParseResponseDto dto = new ParseDtoMapper().toResponseDto(result);

		assertEquals("key-1", dto.getStorageKey());
		List<FormulaPageResultDto> pages = dto.getFormulaPages();
		assertEquals(2, pages.size());
		assertEquals(1, pages.get(0).getOrder());
		assertEquals(2, pages.get(0).getPageNumber());
		assertEquals(2, pages.get(1).getOrder());
		assertEquals(5, pages.get(1).getPageNumber());
	}
}