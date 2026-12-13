package dddan.paper_summary.config;

import com.google.cloud.storage.Storage;
import com.google.cloud.storage.StorageOptions;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * GCS 클라이언트 설정
 * - paperbite.storage.type=gcs 이거나 설정이 없을 때만 활성화된다. (local 모드에서는 GCS 빈을 만들지 않음)
 */
@Configuration
@ConditionalOnProperty(name = "paperbite.storage.type", havingValue = "gcs", matchIfMissing = true)
public class GcsConfig {

	@Bean
	public Storage storage() {
		return StorageOptions.getDefaultInstance().getService();
	}
}