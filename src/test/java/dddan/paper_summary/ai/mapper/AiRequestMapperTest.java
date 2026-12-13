package dddan.paper_summary.ai.mapper;

import dddan.paper_summary.ai.dto.AiRequestDto;
import dddan.paper_summary.parse.domain.model.SectionAsset;
import dddan.paper_summary.parse.domain.model.TableAsset;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

class AiRequestMapperTest {

	@Test
	@DisplayName("CSV 없이 이미지만 있는 표는 AI 요청의 표 목록에 넣지 않는다")
	void skipsTablesWithoutCsv() {
		SectionAsset section = SectionAsset.builder().sectionOrder(1).title("1 Intro").content("text").startPage(1).build();
		List<TableAsset> tables = List.of(
			TableAsset.builder().sectionOrder(1).tablePath("papers/k/tables/table-001.csv").build(),
			TableAsset.builder().sectionOrder(1).tablePath(null).imagePath("papers/k/tables/table-002.png").build(),
			TableAsset.builder().sectionOrder(1).tablePath(" ").build());

		AiRequestDto request = AiRequestMapper.toAiRequest("k", "title", "toc", List.of(), List.of(section), tables, List.of());

		assertEquals(List.of("papers/k/tables/table-001.csv"), request.getSections().get(0).getTables());
	}
}
