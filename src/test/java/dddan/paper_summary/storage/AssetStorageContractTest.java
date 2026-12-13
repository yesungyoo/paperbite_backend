package dddan.paper_summary.storage;

import dddan.paper_summary.parse.domain.AssetStorage;
import dddan.paper_summary.parse.domain.model.AssetType;
import dddan.paper_summary.storage.service.ObjectStorageService;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;

/**
 * AssetStorage 계약: 구현체와 관계없이 objectName(papers/{key}/...)을 반환한다.
 */
class AssetStorageContractTest {

	private static final byte[] BYTES = "data".getBytes();

	@TempDir
	Path tempDir;

	@Test
	@DisplayName("local과 gcs 어댑터는 같은 입력에 같은 objectName을 반환한다")
	void adaptersReturnSameObjectName() {
		AssetStorage local = new LocalAssetStorageAdapter(tempDir.toString());
		AssetStorage gcs = new GcsAssetStorageAdapter(mock(ObjectStorageService.class));

		for (AssetType type : AssetType.values()) {
			if (type.isSubTable()) {
				String expected = type.subTablePath("key-1", 3, "a");

				assertEquals(expected, local.storeSubTable(BYTES, type, "key-1", 3, "a"));
				assertEquals(expected, gcs.storeSubTable(BYTES, type, "key-1", 3, "a"));
			} else {
				String expected = type.objectPath("key-1", 3);

				assertEquals(expected, local.store(BYTES, type, "key-1", 3));
				assertEquals(expected, gcs.store(BYTES, type, "key-1", 3));
			}
		}
	}

	@Test
	@DisplayName("local 어댑터는 하위표 objectName 위치에 파일을 쓴다")
	void localWritesSubTableAtObjectName() throws Exception {
		AssetStorage local = new LocalAssetStorageAdapter(tempDir.toString());

		String objectName = local.storeSubTable(BYTES, AssetType.SUBTABLE_CSV, "key-1", 2, "b");

		assertEquals("papers/key-1/tables/table-002/subtable-b/table.csv", objectName);
		assertArrayEquals(BYTES, Files.readAllBytes(tempDir.resolve(objectName)));
	}

	@Test
	@DisplayName("local 어댑터는 objectName 위치에 파일을 쓴다")
	void localWritesFileAtObjectName() throws Exception {
		AssetStorage local = new LocalAssetStorageAdapter(tempDir.toString());

		String objectName = local.store(BYTES, AssetType.FIGURE_PNG, "key-1", 1);

		assertEquals("papers/key-1/figures/figure-001.png", objectName);
		assertArrayEquals(BYTES, Files.readAllBytes(tempDir.resolve(objectName)));
	}

	@Test
	@DisplayName("gcs 어댑터는 objectName과 AssetType의 Content-Type으로 업로드한다")
	void gcsUploadsWithObjectNameAndContentType() {
		ObjectStorageService service = mock(ObjectStorageService.class);
		AssetStorage gcs = new GcsAssetStorageAdapter(service);

		gcs.store(BYTES, AssetType.TABLE_CSV, "key-1", 2);

		verify(service).upload("papers/key-1/tables/table-002.csv", BYTES, "text/csv");
	}

	@Test
	@DisplayName("local 어댑터의 deleteAll은 해당 키의 자산만 지운다")
	void localDeleteAllRemovesOnlyThatKey() {
		AssetStorage local = new LocalAssetStorageAdapter(tempDir.toString());

		local.store(BYTES, AssetType.FIGURE_PNG, "key-1", 1);
		local.store(BYTES, AssetType.TABLE_CSV, "key-1", 1);
		local.store(BYTES, AssetType.FIGURE_PNG, "key-2", 1);

		local.deleteAll("key-1");

		assertFalse(Files.exists(tempDir.resolve("papers/key-1")));
		assertTrue(Files.exists(tempDir.resolve("papers/key-2/figures/figure-001.png")));
	}

	@Test
	@DisplayName("gcs 어댑터의 deleteAll은 해당 키 prefix로 삭제한다")
	void gcsDeleteAllUsesKeyPrefix() {
		ObjectStorageService service = mock(ObjectStorageService.class);
		AssetStorage gcs = new GcsAssetStorageAdapter(service);

		gcs.deleteAll("key-1");

		verify(service).deleteByPrefix("papers/key-1/");
	}
}
