package dddan.paper_summary.parse;

import dddan.paper_summary.parse.domain.AssetStorage;
import dddan.paper_summary.common.error.DomainException;
import dddan.paper_summary.parse.domain.layout.DocumentLayout;
import dddan.paper_summary.parse.domain.model.*;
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
		public void deleteAll(String paperKey) {
			deletedKeys.add(paperKey);
		}
	}

    @Test void imageOnlyAndCsvOnlyHaveIndependentStoredPaths() throws Exception {
        FailingStorage storage = new FailingStorage(-1);
        Path png = Files.writeString(tempDir.resolve("image.png"), "png");
        Path csv = Files.writeString(tempDir.resolve("data.csv"), "Model,Score");
        var imageOnly = TableAsset.builder().pageNumber(1).caption("Table 1").imagePath(png.toString()).build();
        var csvOnly = TableAsset.builder().pageNumber(1).caption("Table 2").tablePath(csv.toString()).build();
        ParseService service = new ParseService(storage, FakePdfHandle::new,
            pdf -> TextAsset.builder().fullText("").pageTexts(List.of()).pageCount(1).build(),
            (pdf, layout) -> List.of(imageOnly, csvOnly), (pdf, layout) -> List.of(),
            (ref, text) -> List.of(), pdf -> Set.of(), (pdf, pages) -> List.of(),
            pdf -> DocumentLayout.empty());
        var result = service.parse(PaperRef.builder().storageKey("key-1").build());
        assertTrue(result.isSuccess());
        assertEquals(2, storage.storeCalls);
        assertTrue(storage.deletedKeys.isEmpty());
        assertNull(result.getTables().get(0).getTablePath());
        assertEquals("papers/key-1/tables/table-001.png", result.getTables().get(0).getImagePath());
        assertEquals("papers/key-1/tables/table-002.csv", result.getTables().get(1).getTablePath());
        assertNull(result.getTables().get(1).getImagePath());
        var dto = new dddan.paper_summary.parse.web.ParseDtoMapper().toResponseDto(result);
        assertEquals("", dto.getTables().get(0).getTablePath());
        assertEquals("papers/key-1/tables/table-001.png", dto.getTables().get(0).getImagePath());
    }
}
