package dddan.paper_summary.common.error;

/**
 * API 공통 에러 응답
 * - code: 클라이언트가 분기할 수 있는 에러 코드
 * - message: 사용자에게 보여줄 수 있는 메시지 (내부 예외 메시지는 담지 않는다)
 */
public record ApiErrorResponse(String code, String message) {
}