package dddan.paper_summary.parse;

import dddan.paper_summary.common.error.DomainException;
import dddan.paper_summary.parse.domain.AssetStorage;
import dddan.paper_summary.parse.domain.TextExtractor;
import dddan.paper_summary.parse.domain.model.*;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

/**
 * 추출 단계에서 예외가 나면 종류와 관계없이 PARSE 실패(422)로 반환하는지 확인한다.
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
		public void deleteAll(String paperKey) {
			deletedKeys.add(paperKey);
		}
	}

	private ParseService serviceWith(AssetStorage storage, TextExtractor textExtractor) {
		return new ParseService(
			storage,
			textExtractor,
			ref -> List.of(),
			ref -> List.of(),
			(ref, text) -> List.of(),
			ref -> Set.of(),
			(ref, pages) -> List.of()
		);
	}

	@Test
	@DisplayName("라이브러리 런타임 예외도 PARSE 실패로 반환하고 저장소는 건드리지 않는다")
	void runtimeExceptionIsParseFailure() {
		RecordingStorage storage = new RecordingStorage();
		ParseService service = serviceWith(storage, ref -> {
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
		ParseService service = serviceWith(storage, ref -> {
			throw new DomainException("PDF_OPEN_FAILED");
		});

		ParseResult result = service.parse(PaperRef.builder().storageKey("key-1").build());

		assertFalse(result.isSuccess());
		assertEquals(ParseResult.FailureType.PARSE, result.getFailureType());
		assertEquals(0, storage.storeCalls);
	}
}