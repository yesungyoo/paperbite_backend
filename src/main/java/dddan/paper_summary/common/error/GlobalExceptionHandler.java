package dddan.paper_summary.common.error;

import dddan.paper_summary.parse.domain.error.DomainException;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.TypeMismatchException;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.ErrorResponse;
import org.springframework.web.bind.MissingServletRequestParameterException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.multipart.MaxUploadSizeExceededException;
import org.springframework.web.multipart.support.MissingServletRequestPartException;

import java.io.IOException;
import java.io.UncheckedIOException;

/**
 * 컨트롤러에서 처리되지 않은 예외를 공통 형식(ApiErrorResponse)으로 변환한다.
 * - 스택 트레이스와 내부 예외 메시지는 응답에 담지 않고 로그로만 남긴다.
 */
@Slf4j
@RestControllerAdvice
public class GlobalExceptionHandler {

	// 컨트롤러에서 지정한 실패 (상태 코드·에러 코드를 그대로 사용)
	@ExceptionHandler(ApiException.class)
	public ResponseEntity<ApiErrorResponse> handleApi(ApiException e) {
		return build(e.getStatus(), e.getCode(), e.getMessage());
	}

	// 요청 본문을 읽을 수 없음 (깨진 JSON 등), 파라미터 타입 불일치
	@ExceptionHandler({HttpMessageNotReadableException.class, TypeMismatchException.class})
	public ResponseEntity<ApiErrorResponse> handleInvalidRequest(Exception e) {
		log.debug("[ERROR] invalid request: {}", e.getMessage());
		return build(HttpStatus.BAD_REQUEST, "INVALID_REQUEST", "요청 형식이 올바르지 않습니다.");
	}

	// 업로드 파일이 설정된 최대 크기를 넘음
	@ExceptionHandler(MaxUploadSizeExceededException.class)
	public ResponseEntity<ApiErrorResponse> handleMaxUploadSize(MaxUploadSizeExceededException e) {
		return build(HttpStatus.PAYLOAD_TOO_LARGE, "FILE_TOO_LARGE", "업로드 가능한 파일 크기를 초과했습니다.");
	}

	// 필수 multipart 파트(file 등) 누락
	@ExceptionHandler(MissingServletRequestPartException.class)
	public ResponseEntity<ApiErrorResponse> handleMissingPart(MissingServletRequestPartException e) {
		return build(HttpStatus.BAD_REQUEST, "MISSING_PARAMETER",
			"필수 파일이 없습니다: " + e.getRequestPartName());
	}

	// 필수 쿼리 파라미터 누락
	@ExceptionHandler(MissingServletRequestParameterException.class)
	public ResponseEntity<ApiErrorResponse> handleMissingParam(MissingServletRequestParameterException e) {
		return build(HttpStatus.BAD_REQUEST, "MISSING_PARAMETER",
			"필수 파라미터가 없습니다: " + e.getParameterName());
	}

	// 파싱·저장 과정의 도메인 예외
	@ExceptionHandler(DomainException.class)
	public ResponseEntity<ApiErrorResponse> handleDomain(DomainException e) {
		log.error("[ERROR] domain exception: {}", e.getMessage(), e);
		return build(HttpStatus.INTERNAL_SERVER_ERROR, "PROCESSING_FAILED", "PDF 처리 중 오류가 발생했습니다.");
	}

	// 임시 파일 저장·읽기 실패
	@ExceptionHandler({IOException.class, UncheckedIOException.class})
	public ResponseEntity<ApiErrorResponse> handleIo(Exception e) {
		log.error("[ERROR] file io failed: {}", e.getMessage(), e);
		return build(HttpStatus.INTERNAL_SERVER_ERROR, "FILE_IO_ERROR", "파일 처리 중 오류가 발생했습니다.");
	}

	// 그 외 모든 예외
	@ExceptionHandler(Exception.class)
	public ResponseEntity<ApiErrorResponse> handleUnknown(Exception e) {
		// 404, 405 등 Spring MVC 표준 예외는 원래 상태 코드를 유지
		if (e instanceof ErrorResponse springError) {
			HttpStatusCode status = springError.getStatusCode();
			return ResponseEntity.status(status)
				.body(new ApiErrorResponse("HTTP_" + status.value(), "요청을 처리할 수 없습니다."));
		}

		log.error("[ERROR] unexpected exception: {}", e.getMessage(), e);
		return build(HttpStatus.INTERNAL_SERVER_ERROR, "INTERNAL_ERROR", "서버 오류가 발생했습니다.");
	}

	private ResponseEntity<ApiErrorResponse> build(HttpStatus status, String code, String message) {
		return ResponseEntity.status(status).body(new ApiErrorResponse(code, message));
	}
}