package dddan.paper_summary.storage;

import dddan.paper_summary.parse.domain.AssetStorage;
import dddan.paper_summary.parse.domain.error.DomainException;
import dddan.paper_summary.parse.domain.model.AssetType;
import dddan.paper_summary.storage.service.ObjectStorageService;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

import java.nio.charset.StandardCharsets;

/**
 * Parse 도메인의 AssetStorage 포트를 GCS(ObjectStorageService)로 연결하는 어댑터
 * store()는 "외부에서 바로 접근 가능한 링크(URL)"를 반환한다
 * - 내부적으로는 ObjectStorageService가 objectName(키)을 만들고 업로드한다
 * - 어댑터가 objectName -> public URL로 조합해 반환한다.
 * - paperbite.storage.type=gcs 이거나 설정이 없을 때 활성화된다.
 * ⚠ 전제:
 * - 버킷(또는 papers/** prefix)이 public read 가능해야 해당 URL로 접근 가능
 */
@Component
@RequiredArgsConstructor
@ConditionalOnProperty(name = "paperbite.storage.type", havingValue = "gcs", matchIfMissing = true)
public class GcsAssetStorageAdapter implements AssetStorage {

	private final ObjectStorageService objectStorageService;

	@Value("${paperbite.gcs.bucket-name}")
	private String bucketName;

	// public URL base
	// (필요하면 CDN 도메인으로 바꿔도 됨)
	private static final String GCS_PUBLIC_BASE = "https://storage.googleapis.com/";

	@Override
	public String store(byte[] bytes, AssetType type, String paperKey, int index) throws DomainException {
		if (bytes == null || bytes.length == 0) {
			throw new DomainException("AssetStorage.store(): bytes is empty");
		}
		if (type == null || paperKey == null || paperKey.isBlank()) {
			throw new DomainException("AssetStorage.store(): type or paperKey is missing");
		}

		try {
			// 종류별 업로드 (objectName 형식은 AssetType.objectPath와 동일)
			String objectName = switch (type) {
				// table은 CSV 문자열 업로드 메서드만 있으므로 bytes -> String 변환
				case TABLE_CSV -> objectStorageService.uploadTableCsv(
					new String(bytes, StandardCharsets.UTF_8), paperKey, index);
				case FIGURE_PNG -> objectStorageService.uploadGeneralImage(bytes, paperKey, index);
				case PAGE_PNG -> objectStorageService.uploadPageImage(bytes, paperKey, index);
			};

			// objectName(키) -> public URL 조합 후 반환
			return toPublicUrl(objectName);

		} catch (Exception e) {
			// DomainException으로 감싸서 도메인 계층으로 전달
			throw new DomainException("GCS upload failed: " + e.getMessage(), e);
		}
	}

	private String toPublicUrl(String objectName) {
		// objectName: papers/xxx/figures/figure-001.png
		return GCS_PUBLIC_BASE + bucketName + "/" + objectName;
	}
}