package dddan.paper_summary.ai.config;

import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.web.client.RestClient;

/**
 * AI 서버 호출용 RestClient 설정
 * - baseUrl, 타임아웃을 AiProperties에서 읽어 적용한다.
 */
@Configuration
@EnableConfigurationProperties(AiProperties.class)
public class AiClientConfig {

	@Bean
	public RestClient aiRestClient(RestClient.Builder builder, AiProperties properties) {
		SimpleClientHttpRequestFactory requestFactory = new SimpleClientHttpRequestFactory();
		requestFactory.setConnectTimeout(properties.connectTimeout());
		requestFactory.setReadTimeout(properties.readTimeout());

		return builder
			.baseUrl(properties.baseUrl())
			.requestFactory(requestFactory)
			.build();
	}
}