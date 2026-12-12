package dddan.paper_summary.ai.client;

import lombok.Getter;

/**
 * AI 서버 호출 실패 (연결 실패, 타임아웃, 4xx/5xx 응답 등)
 * - code, publicMessage: 클라이언트 응답에 담는 값 (내부 주소·응답 원문 없음)
 * - getMessage(): 로그용 상세 내용
 */
@Getter
public class AiClientException extends RuntimeException {

	private final String code;
	private final String publicMessage;

	public AiClientException(String code, String publicMessage, String detail) {
		super(detail);
		this.code = code;
		this.publicMessage = publicMessage;
	}

	public AiClientException(String code, String publicMessage, String detail, Throwable cause) {
		super(detail, cause);
		this.code = code;
		this.publicMessage = publicMessage;
	}
}