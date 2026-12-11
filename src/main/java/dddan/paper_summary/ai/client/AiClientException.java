package dddan.paper_summary.ai.client;

/**
 * AI 서버 호출 실패 (연결 실패, 타임아웃, 4xx/5xx 응답 등)
 */
public class AiClientException extends RuntimeException {

	public AiClientException(String message) {
		super(message);
	}

	public AiClientException(String message, Throwable cause) {
		super(message, cause);
	}
}