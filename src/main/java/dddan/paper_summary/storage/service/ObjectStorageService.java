package dddan.paper_summary.storage.service;

import com.google.cloud.storage.Blob;
import com.google.cloud.storage.BlobInfo;
import com.google.cloud.storage.Storage;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Service;

/**
 * Google Cloud Storage 업로드·삭제
 * - 경로(objectName)와 Content-Type은 호출하는 쪽이 정한다. (AssetType 기준)
 * - paperbite.storage.type=gcs 이거나 설정이 없을 때만 활성화된다.
 */
@Service
@ConditionalOnProperty(name = "paperbite.storage.type", havingValue = "gcs", matchIfMissing = true)
public class ObjectStorageService {

	private final Storage storage;
	private final String bucketName;

	public ObjectStorageService(Storage storage,
		@Value("${paperbite.gcs.bucket-name}") String bucketName) {
		this.storage = storage;
		this.bucketName = bucketName;
	}

	/**
	 * 바이트 배열을 objectName 위치에 업로드
	 */
	public void upload(String objectName, byte[] bytes, String contentType) {
		BlobInfo blobInfo = BlobInfo.newBuilder(bucketName, objectName)
			.setContentType(contentType)
			.build();

		storage.create(blobInfo, bytes);
	}

	/**
	 * prefix로 시작하는 객체를 모두 삭제
	 */
	public void deleteByPrefix(String prefix) {
		for (Blob blob : storage.list(bucketName, Storage.BlobListOption.prefix(prefix)).iterateAll()) {
			blob.delete();
		}
	}
}