package dddan.paper_summary.storage;

import dddan.paper_summary.parse.domain.AssetStorage;
import dddan.paper_summary.common.error.DomainException;
import dddan.paper_summary.parse.domain.model.AssetType;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Comparator;
import java.util.stream.Stream;

/**
 * 개발용 AssetStorage 구현체: 로컬 디스크에 저장한다.
 * - paperbite.storage.type=local 일 때 활성화된다. (dev 프로필 기본값)
 * - 저장 경로 형식은 AssetType(objectPath, subTablePath)을 따른다.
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
		validate(bytes, type, paperKey);
		return write(bytes, type.objectPath(paperKey, index));
	}

	@Override
	public String storeSubTable(byte[] bytes, AssetType type, String paperKey, int tableIndex, String label)
		throws DomainException {
		validate(bytes, type, paperKey);
		return write(bytes, type.subTablePath(paperKey, tableIndex, label));
	}

	@Override
	public void deleteAll(String paperKey) throws DomainException {
		if (paperKey == null || paperKey.isBlank()) return;

		Path dir = resolveInsideBase(AssetType.keyPrefix(paperKey));
		if (!Files.exists(dir)) return;

		try (Stream<Path> paths = Files.walk(dir)) {
			for (Path p : paths.sorted(Comparator.reverseOrder()).toList()) {   // 파일 먼저, 폴더는 나중에
				Files.deleteIfExists(p);
			}
		} catch (IOException e) {
			throw new DomainException("Local delete failed: " + e.getMessage(), e);
		}
	}

	private String write(byte[] bytes, String objectPath) {
		Path target = resolveInsideBase(objectPath);
		try {
			Files.createDirectories(target.getParent());
			Files.write(target, bytes);
			return objectPath;
		} catch (IOException e) {
			throw new DomainException("Local store failed: " + e.getMessage(), e);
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

	/** baseDir 밖으로 나가는 경로 차단 */
	private Path resolveInsideBase(String relativePath) {
		Path target = baseDir.resolve(relativePath).normalize();
		if (!target.startsWith(baseDir) || target.equals(baseDir)) {
			throw new DomainException("AssetStorage: invalid path " + relativePath);
		}
		return target;
	}
}