package dddan.paper_summary.arxiv.config;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.util.unit.DataSize;

import java.time.Duration;

/**
 * arXiv 연동 설정 (paperbite.arxiv.*)
 */
@ConfigurationProperties(prefix = "paperbite.arxiv")
public record ArxivProperties(
	String apiUrl,
	Duration connectTimeout,
	Duration readTimeout,
	Duration downloadReadTimeout,
	DataSize maxPdfSize,
	String userAgent
) {
}