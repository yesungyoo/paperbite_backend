package dddan.paper_summary.ai.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.time.Duration;

/**
 * AI 분석 서버 연동 설정 (application.yaml의 paperbite.ai.*)
 *
 * @param baseUrl        AI 서버 주소 (예: http://127.0.0.1:5000)
 * @param analyzePath    분석 요청 경로 (Flask: /analyze)
 * @param connectTimeout 연결 타임아웃 - 서버가 꺼져 있으면 빨리 실패
 * @param readTimeout    응답 대기 타임아웃 - 그림·수식마다 LLM을 순차 호출하므로 넉넉하게
 */
@ConfigurationProperties(prefix = "paperbite.ai")
public record AiProperties(
	String baseUrl,
	String analyzePath,
	Duration connectTimeout,
	Duration readTimeout
) {
}