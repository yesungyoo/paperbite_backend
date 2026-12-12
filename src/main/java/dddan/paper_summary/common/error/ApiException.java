package dddan.paper_summary.common.error;

import lombok.Getter;
import org.springframework.http.HttpStatus;

/**
 * 컨트롤러에서 상태 코드와 에러 코드를 지정해 실패를 응답할 때 사용하는 예외
 * - GlobalExceptionHandler가 ApiErrorResponse로 변환한다.
 */
@Getter
public class ApiException extends RuntimeException {

	private final HttpStatus status;
	private final String code;

	public ApiException(HttpStatus status, String code, String message) {
		super(message);
		this.status = status;
		this.code = code;
	}
}