package dddan.paper_summary.arxiv.service;

import lombok.Getter;

/**
 * arXiv 연동 실패 (서비스 계층 예외)
 * - reason: 실패 종류. HTTP 상태 코드로의 변환은 ArxivController가 담당한다.
 * - getMessage(): 로그용 상세 내용
 */
@Getter
public class ArxivException extends RuntimeException {

	public enum Reason {
		INVALID_URL,        // arXiv 주소·ID 형식이 아님
		NOT_FOUND,          // 해당 논문 없음
		UNAVAILABLE,        // arXiv API 연결 실패·타임아웃·오류 응답
		BAD_RESPONSE,       // arXiv 응답 XML을 읽을 수 없음
		DOWNLOAD_FAILED,    // PDF 다운로드 실패 (HTTP 오류, PDF 아님, 허용되지 않은 호스트 등)
		PDF_TOO_LARGE       // PDF가 최대 크기 초과
	}

	private final Reason reason;

	public ArxivException(Reason reason, String detail) {
		super(detail);
		this.reason = reason;
	}

	public ArxivException(Reason reason, String detail, Throwable cause) {
		super(detail, cause);
		this.reason = reason;
	}
}