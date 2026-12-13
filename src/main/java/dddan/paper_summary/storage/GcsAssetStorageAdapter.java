package dddan.paper_summary.storage;

import dddan.paper_summary.parse.domain.AssetStorage;
import dddan.paper_summary.common.error.DomainException;
import dddan.paper_summary.parse.domain.model.AssetType;
import dddan.paper_summary.storage.service.ObjectStorageService;
import lombok.RequiredArgsConstructor;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

/**
 * Parse 도메인의 AssetStorage 포트를 GCS(ObjectStorageService)로 연결하는 어댑터
 * - 저장 위치와 Content-Type은 AssetType이 정한다.
 * - 반환값은 objectName(papers/{key}/...)으로, local 어댑터와 같은 형식이다.
 * - paperbite.storage.type=gcs 이거나 설정이 없을 때 활성화된다.
 */
@Component
@RequiredArgsConstructor
@ConditionalOnProperty(name = "paperbite.storage.type", havingValue = "gcs", matchIfMissing = true)
public class GcsAssetStorageAdapter implements AssetStorage {

	private final ObjectStorageService objectStorageService;

	@Override
	public String store(byte[] bytes, AssetType type, String paperKey, int index) throws DomainException {
		validate(bytes, type, paperKey);
		return upload(bytes, type, type.objectPath(paperKey, index));
	}

	@Override
	public String storeSubTable(byte[] bytes, AssetType type, String paperKey, int tableIndex, String label)
		throws DomainException {
		validate(bytes, type, paperKey);
		return upload(bytes, type, type.subTablePath(paperKey, tableIndex, label));
	}

	@Override
	public void deleteAll(String paperKey) throws DomainException {
		if (paperKey == null || paperKey.isBlank()) return;

		try {
			objectStorageService.deleteByPrefix(AssetType.keyPrefix(paperKey));
		} catch (Exception e) {
			throw new DomainException("GCS delete failed: " + e.getMessage(), e);
		}
	}

	private String upload(byte[] bytes, AssetType type, String objectName) {
		try {
			objectStorageService.upload(objectName, bytes, type.contentType());
			return objectName;
		} catch (Exception e) {
			// DomainException으로 감싸서 도메인 계층으로 전달
			throw new DomainException("GCS upload failed: " + e.getMessage(), e);
		}
	}

	private static void validate(byte[] bytes, AssetType type, String paperKey) {
		if (bytes == null || bytes.length == 0) {
			throw new DomainException("AssetStorage.store(): bytes is empty");
		}
		if (type == null || paperKey == null || paperKey.isBlank()) {
			throw new DomainException("AssetStorage.store(): type or paperKey is missing");
		}
	}
}
