package dddan.paper_summary.parse;

import dddan.paper_summary.parse.domain.AssetStorage;
import dddan.paper_summary.common.error.DomainException;
import dddan.paper_summary.parse.domain.layout.DocumentLayout;
import dddan.paper_summary.parse.domain.model.*;
import dddan.paper_summary.parse.dto.ParseResponseDto;
import dddan.paper_summary.parse.web.ParseDtoMapper;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

class TableAssetFallbackStorageTest {

	@TempDir
	Path tempDir;

	/** n번째 store 호출에서 실패하는 가짜 저장소 */
	static class FailingStorage implements AssetStorage {
		private final int failOn;
		int storeCalls = 0;
		final List<String> deletedKeys = new ArrayList<>();

		FailingStorage(int failOn) { this.failOn = failOn; }

		@Override
		public String store(byte[] bytes, AssetType type, String paperKey, int index) {
			storeCalls++;
			if (storeCalls == failOn) throw new DomainException("storage down");
			return type.objectPath(paperKey, index);
		}

		@Override
		public String storeSubTable(byte[] bytes, AssetType type, String paperKey, int tableIndex, String label) {
			storeCalls++;
			if (storeCalls == failOn) throw new DomainException("storage down");
			return type.subTablePath(paperKey, tableIndex, label);
		}

		@Override
		public void deleteAll(String paperKey) {
			deletedKeys.add(paperKey);
		}
	}

	@Test
	@DisplayName("이미지만 있는 표와 CSV만 있는 표는 있는 자산만 저장하고, 응답에서 없는 CSV 경로는 빈 문자열")
	void imageOnlyAndCsvOnlyHaveIndependentStoredPaths() throws Exception {
		FailingStorage storage = new FailingStorage(-1);   // 실패하지 않는 저장소
		Path png = Files.writeString(tempDir.resolve("image.png"), "png");
		Path csv = Files.writeString(tempDir.resolve("data.csv"), "Model,Score");
		TableAsset imageOnly = TableAsset.builder().pageNumber(1).caption("Table 1").imagePath(png.toString()).build();
		TableAsset csvOnly = TableAsset.builder().pageNumber(1).caption("Table 2").tablePath(csv.toString()).build();

		ParseService service = new ParseService(
			storage,
			FakePdfHandle::new,
			pdf -> TextAsset.builder().fullText("").pageTexts(List.of()).pageCount(1).build(),
			(pdf, layout) -> List.of(imageOnly, csvOnly),   // 표
			(pdf, layout) -> List.of(),                     // 그림
			(ref, text, layout) -> List.of(),                       // 섹션
			pdf -> Set.of(),                                // 수식 페이지
			(pdf, pages) -> List.of(),                      // 페이지 이미지
			pdf -> DocumentLayout.empty());

		ParseResult result = service.parse(PaperRef.builder().storageKey("key-1").build());

		assertTrue(result.isSuccess());
		assertEquals(2, storage.storeCalls);
		assertTrue(storage.deletedKeys.isEmpty());

		TableAsset storedImageOnly = result.getTables().get(0);
		TableAsset storedCsvOnly = result.getTables().get(1);
		assertNull(storedImageOnly.getTablePath());
		assertEquals("papers/key-1/tables/table-001.png", storedImageOnly.getImagePath());
		assertEquals("papers/key-1/tables/table-002.csv", storedCsvOnly.getTablePath());
		assertNull(storedCsvOnly.getImagePath());

		ParseResponseDto dto = new ParseDtoMapper().toResponseDto(result);
		assertEquals("", dto.getTables().get(0).getTablePath());
		assertEquals("papers/key-1/tables/table-001.png", dto.getTables().get(0).getImagePath());
	}

	@Test
	@DisplayName("하위표 자산은 부모 표 번호 폴더 아래 라벨 폴더에 저장된다")
	void subTablesAreStoredUnderParentTable() throws Exception {
		FailingStorage storage = new FailingStorage(-1);
		Path csv = Files.writeString(tempDir.resolve("parent.csv"), "Model,Score");
		Path childCsv = Files.writeString(tempDir.resolve("child.csv"), "a,b");
		Path childPng = Files.writeString(tempDir.resolve("child.png"), "png");
		Path childDesc = Files.writeString(tempDir.resolve("child.txt"), "(a) desc");
		SubTableAsset child = new SubTableAsset("a", "(a) desc", null, null,
			childCsv.toString(), childPng.toString(), childDesc.toString());
		TableAsset table = TableAsset.builder().pageNumber(1).caption("Table 1")
			.tablePath(csv.toString()).subTables(List.of(child)).build();

		ParseService service = new ParseService(
			storage,
			FakePdfHandle::new,
			pdf -> TextAsset.builder().fullText("").pageTexts(List.of()).pageCount(1).build(),
			(pdf, layout) -> List.of(table),   // 표
			(pdf, layout) -> List.of(),        // 그림
			(ref, text, layout) -> List.of(),          // 섹션
			pdf -> Set.of(),                   // 수식 페이지
			(pdf, pages) -> List.of(),         // 페이지 이미지
			pdf -> DocumentLayout.empty());

		ParseResult result = service.parse(PaperRef.builder().storageKey("key-1").build());

		assertTrue(result.isSuccess());
		assertEquals(4, storage.storeCalls);

		TableAsset stored = result.getTables().get(0);
		SubTableAsset storedChild = stored.getSubTables().get(0);
		assertEquals("papers/key-1/tables/table-001.csv", stored.getTablePath());
		assertEquals("papers/key-1/tables/table-001/subtable-a/table.csv", storedChild.tablePath());
		assertEquals("papers/key-1/tables/table-001/subtable-a/table.png", storedChild.imagePath());
		assertEquals("papers/key-1/tables/table-001/subtable-a/description.txt", storedChild.descriptionPath());
	}
}
