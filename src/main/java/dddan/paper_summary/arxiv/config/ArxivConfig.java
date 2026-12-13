package dddan.paper_summary.arxiv.config;

import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.web.client.RestTemplate;

/**
 * arXiv API 호출용 RestTemplate
 * - 연결·읽기 타임아웃 설정 (arXiv가 응답하지 않을 때 요청이 무기한 대기하지 않도록)
 * - 모든 요청에 설정된 User-Agent를 붙인다
 */
@Configuration
@EnableConfigurationProperties(ArxivProperties.class)
public class ArxivConfig {

	@Bean
	public RestTemplate arxivRestTemplate(ArxivProperties properties) {
		SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
		factory.setConnectTimeout(properties.connectTimeout());
		factory.setReadTimeout(properties.readTimeout());

		RestTemplate restTemplate = new RestTemplate(factory);
		restTemplate.getInterceptors().add((request, body, execution) -> {
			request.getHeaders().set("User-Agent", properties.userAgent());
			return execution.execute(request, body);
		});
		return restTemplate;
	}
}