package dddan.paper_summary.parse;

import dddan.paper_summary.common.error.DomainException;
import dddan.paper_summary.parse.domain.AssetStorage;
import dddan.paper_summary.parse.domain.SectionTextExtractor;
import dddan.paper_summary.parse.domain.TextExtractor;
import dddan.paper_summary.parse.domain.layout.DocumentLayout;
import dddan.paper_summary.parse.domain.model.*;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

/**
 * 추출기 호출 중 예외는 종류와 관계없이 PARSE 실패(422)로 반환하고,
 * 추출 이후 단계의 예외는 PARSE로 바꾸지 않는지 확인한다.
 */
class ParseServiceExtractionFailureTest {

	/** 호출 기록만 남기는 저장소 */
	static class RecordingStorage implements AssetStorage {
		int storeCalls = 0;
		final List<String> deletedKeys = new ArrayList<>();

		@Override
		public String store(byte[] bytes, AssetType type, String paperKey, int index) {
			storeCalls++;
			return type.objectPath(paperKey, index);
		}

		@Override
		public String storeSubTable(byte[] bytes, AssetType type, String paperKey, int tableIndex, String label) {
			storeCalls++;
			return type.subTablePath(paperKey, tableIndex, label);
		}

		@Override
		public void deleteAll(String paperKey) {
			deletedKeys.add(paperKey);
		}
	}

	private static final TextExtractor EMPTY_TEXT =
		pdf -> TextAsset.builder().fullText("").pageTexts(List.of()).pageCount(1).build();

	private ParseService serviceWith(AssetStorage storage, TextExtractor textExtractor) {
		return serviceWith(storage, textExtractor, (ref, text, layout) -> List.of());
	}

	private ParseService serviceWith(AssetStorage storage, TextExtractor textExtractor,
		SectionTextExtractor sectionTextExtractor) {
		return new ParseService(
			storage,
			FakePdfHandle::new,
			textExtractor,
			(pdf, layout) -> List.of(),
			(pdf, layout) -> List.of(),
			sectionTextExtractor,
			pdf -> Set.of(),
			(pdf, pages) -> List.of(),
			pdf -> DocumentLayout.empty()
		);
	}

	@Test
	@DisplayName("라이브러리 런타임 예외도 PARSE 실패로 반환하고 저장소는 건드리지 않는다")
	void runtimeExceptionIsParseFailure() {
		RecordingStorage storage = new RecordingStorage();
		ParseService service = serviceWith(storage, pdf -> {
			throw new IllegalStateException("broken xref table");
		});

		ParseResult result = service.parse(PaperRef.builder().storageKey("key-1").build());

		assertFalse(result.isSuccess());
		assertEquals(ParseResult.FailureType.PARSE, result.getFailureType());
		assertEquals(0, storage.storeCalls);
		assertTrue(storage.deletedKeys.isEmpty());
	}

	@Test
	@DisplayName("DomainException은 기존처럼 PARSE 실패로 반환한다")
	void domainExceptionIsParseFailure() {
		RecordingStorage storage = new RecordingStorage();
		ParseService service = serviceWith(storage, pdf -> {
			throw new DomainException("PDF_OPEN_FAILED");
		});

		ParseResult result = service.parse(PaperRef.builder().storageKey("key-1").build());

		assertFalse(result.isSuccess());
		assertEquals(ParseResult.FailureType.PARSE, result.getFailureType());
		assertEquals(0, storage.storeCalls);
	}

	@Test
	@DisplayName("추출 이후 매핑 단계의 예외는 PARSE 실패로 바꾸지 않는다 (서버 오류로 구분)")
	void mappingErrorIsNotParseFailure() {
		RecordingStorage storage = new RecordingStorage();
		// 섹션 목록에 null이 섞이면 시작 페이지 매핑에서 NPE (우리 코드의 버그 상황)
		ParseService service = serviceWith(storage, EMPTY_TEXT,
			(ref, text, layout) -> Arrays.asList((SectionAsset) null));

		assertThrows(NullPointerException.class,
			() -> service.parse(PaperRef.builder().storageKey("key-1").build()));
		assertEquals(0, storage.storeCalls);
	}
}