package dddan.paper_summary.parse.domain.model;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/**
 * 하위표 자산 저장 경로: 부모 표 번호 폴더 아래 하위표 라벨 폴더
 */
class CompositeAssetPathTest {

	@Test
	@DisplayName("하위표 CSV·이미지·설명은 부모 표 번호와 라벨 폴더 아래에 저장된다")
	void childPathsKeepParentAndLabel() {
		assertEquals("papers/key/tables/table-002/subtable-a/table.csv", AssetType.SUBTABLE_CSV.subTablePath("key", 2, "a"));
		assertEquals("papers/key/tables/table-002/subtable-a/table.png", AssetType.SUBTABLE_PNG.subTablePath("key", 2, "a"));
		assertEquals("papers/key/tables/table-002/subtable-a/description.txt", AssetType.SUBTABLE_DESCRIPTION.subTablePath("key", 2, "a"));
	}

	@Test
	@DisplayName("일반 표 경로는 하위표 추가 전과 같다")
	void parentPathUnchanged() {
		assertEquals("papers/key/tables/table-002.csv", AssetType.TABLE_CSV.objectPath("key", 2));
	}

	@Test
	@DisplayName("경로 조작이 가능한 라벨과 0 이하의 표 번호는 거부한다")
	void rejectsInvalidSubTable() {
		assertThrows(IllegalArgumentException.class, () -> AssetType.SUBTABLE_CSV.subTablePath("key", 2, "../a"));
		assertThrows(IllegalArgumentException.class, () -> AssetType.SUBTABLE_CSV.subTablePath("key", 2, "ab"));
		assertThrows(IllegalArgumentException.class, () -> AssetType.SUBTABLE_CSV.subTablePath("key", 0, "a"));
	}

	@Test
	@DisplayName("일반 자산과 하위표 자산은 서로의 경로 메서드를 쓸 수 없다")
	void rejectsWrongPathMethod() {
		assertThrows(IllegalStateException.class, () -> AssetType.SUBTABLE_CSV.objectPath("key", 2));
		assertThrows(IllegalStateException.class, () -> AssetType.TABLE_CSV.subTablePath("key", 2, "a"));
	}
}
