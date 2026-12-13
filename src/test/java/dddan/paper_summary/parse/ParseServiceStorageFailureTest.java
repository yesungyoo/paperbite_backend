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

class ParseServiceStorageFailureTest {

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

	private ParseService serviceWith(AssetStorage storage, List<FigureAsset> figures) {
		return new ParseService(
			storage,
			FakePdfHandle::new,          // PDF 열기 (가짜)
			pdf -> TextAsset.builder().fullText("").pageTexts(List.of()).pageCount(1).build(),
			(pdf, layout) -> List.of(),  // 표 없음
			(pdf, layout) -> figures,    // 그림
			(ref, text, layout) -> List.of(),    // 섹션 없음
			pdf -> Set.of(),             // 수식 페이지 없음
			(pdf, pages) -> List.of(),
			pdf -> DocumentLayout.empty()
		);
	}

	private FigureAsset figure(String name) throws Exception {
		Path file = Files.writeString(tempDir.resolve(name), "png");
		return FigureAsset.builder().pageNumber(1).imagePath(file.toString()).build();
	}

	@Test
	@DisplayName("업로드 도중 실패하면 저장된 자산을 지우고 STORAGE 실패를 반환한다")
	void cleansUpWhenUploadFails() throws Exception {
		FailingStorage storage = new FailingStorage(2);   // 두 번째 그림에서 실패
		ParseService service = serviceWith(storage, List.of(figure("a.png"), figure("b.png")));

		ParseResult result = service.parse(PaperRef.builder().storageKey("key-1").build());

		assertFalse(result.isSuccess());
		assertEquals(ParseResult.FailureType.STORAGE, result.getFailureType());
		assertEquals(List.of("key-1"), storage.deletedKeys);
	}

	@Test
	@DisplayName("업로드가 모두 성공하면 삭제하지 않는다")
	void doesNotCleanUpOnSuccess() throws Exception {
		FailingStorage storage = new FailingStorage(-1);  // 실패하지 않음
		ParseService service = serviceWith(storage, List.of(figure("a.png")));

		ParseResult result = service.parse(PaperRef.builder().storageKey("key-1").build());

		assertTrue(result.isSuccess());
		assertTrue(storage.deletedKeys.isEmpty());
		assertEquals("papers/key-1/figures/figure-001.png", result.getFigures().get(0).getImagePath());
	}
}