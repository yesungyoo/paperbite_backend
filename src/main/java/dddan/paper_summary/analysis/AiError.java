package dddan.paper_summary.analysis;

/**
 * AI 분석 실패 사유 (서비스 계층 타입)
 * - code: 실패 종류 (AI_UNAVAILABLE 등)
 * - message: 사용자에게 보여줄 수 있는 고정 문구 (내부 주소·응답 원문 없음)
 * - 응답 형식(ApiErrorResponse)으로의 변환은 웹 계층이 담당한다.
 */
public record AiError(String code, String message) {
}