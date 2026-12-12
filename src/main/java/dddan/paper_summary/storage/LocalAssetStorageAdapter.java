package dddan.paper_summary.storage;

import dddan.paper_summary.parse.domain.AssetStorage;
import dddan.paper_summary.parse.domain.error.DomainException;
import dddan.paper_summary.parse.domain.model.AssetType;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

/**
 * 개발용 AssetStorage 구현체: 로컬 디스크에 저장한다.
 * - paperbite.storage.type=local 일 때 활성화된다. (dev 프로필 기본값)
 * - 저장 경로 형식은 AssetType.objectPath를 따른다.
 * - 반환값은 서버 절대 경로가 아닌 저장 키 경로(papers/{key}/...)로, 서버 디렉터리 구조를 노출하지 않는다.
 */
@Component
@ConditionalOnProperty(name = "paperbite.storage.type", havingValue = "local")
public class LocalAssetStorageAdapter implements AssetStorage {

	private final Path baseDir;

	public LocalAssetStorageAdapter(
		@Value("${paperbite.storage.local.base-dir:local-storage}") String baseDir) {
		this.baseDir = Path.of(baseDir).toAbsolutePath().normalize();
	}

	@Override
	public String store(byte[] bytes, AssetType type, String paperKey, int index) throws DomainException {
		if (bytes == null || bytes.length == 0) {
			throw new DomainException("AssetStorage.store(): bytes is empty");
		}
		if (type == null || paperKey == null || paperKey.isBlank()) {
			throw new DomainException("AssetStorage.store(): type or paperKey is missing");
		}

		String objectPath = type.objectPath(paperKey, index);
		Path target = baseDir.resolve(objectPath).normalize();

		// baseDir 밖으로 나가는 경로 차단
		if (!target.startsWith(baseDir)) {
			throw new DomainException("AssetStorage.store(): invalid path " + objectPath);
		}

		try {
			Files.createDirectories(target.getParent());
			Files.write(target, bytes);
			return objectPath;
		} catch (IOException e) {
			throw new DomainException("Local store failed: " + e.getMessage(), e);
		}
	}
}