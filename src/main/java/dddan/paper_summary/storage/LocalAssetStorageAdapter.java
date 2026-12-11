package dddan.paper_summary.storage;

import dddan.paper_summary.parse.domain.AssetStorage;
import dddan.paper_summary.parse.domain.error.DomainException;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

/**
 * Parse 도메인의 AssetStorage 포트를 로컬 파일시스템으로 구현한 어댑터
 * - 개발/테스트 환경에서 GCS 없이 파싱 흐름을 확인하기 위해 사용한다.
 * - paperbite.storage.type=local 일 때만 활성화된다.
 * - pathHint(예: papers/{paperId}/figures/figure-001.png)를 baseDir 아래 그대로 저장하고
 *   저장된 파일의 절대 경로를 반환한다.
 */
@Slf4j
@Component
@ConditionalOnProperty(name = "paperbite.storage.type", havingValue = "local")
public class LocalAssetStorageAdapter implements AssetStorage {

	private final Path baseDir;

	public LocalAssetStorageAdapter(
		@Value("${paperbite.storage.local.base-dir:local-storage}") String baseDir
	) {
		this.baseDir = Path.of(baseDir).toAbsolutePath().normalize();
	}

	@Override
	public String store(byte[] bytes, String pathHint) throws DomainException {
		if (bytes == null || bytes.length == 0) {
			throw new DomainException("AssetStorage.store(): bytes is empty");
		}
		if (pathHint == null || pathHint.isBlank()) {
			throw new DomainException("AssetStorage.store(): pathHint is blank");
		}

		// pathHint가 baseDir 밖을 가리키지 못하도록 막는다 (예: ../../etc)
		Path target = baseDir.resolve(pathHint).normalize();
		if (!target.startsWith(baseDir)) {
			throw new DomainException("AssetStorage.store(): invalid pathHint " + pathHint);
		}

		try {
			Files.createDirectories(target.getParent());
			Files.write(target, bytes);
			log.debug("[LocalStorage] saved {}", target);
			return target.toString();
		} catch (IOException e) {
			throw new DomainException("Local storage failed: " + e.getMessage(), e);
		}
	}
}