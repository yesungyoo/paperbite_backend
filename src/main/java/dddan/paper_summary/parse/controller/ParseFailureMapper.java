package dddan.paper_summary.parse.controller;

import dddan.paper_summary.common.error.ApiException;
import dddan.paper_summary.parse.domain.model.ParseResult;
import org.springframework.http.HttpStatus;

/**
 * 파싱 실패 결과를 API 에러로 변환한다. (파싱·분석·arXiv 컨트롤러 공통)
 * - PARSE: 422 PARSE_FAILED (PDF를 처리할 수 없음)
 * - STORAGE: 500 STORAGE_FAILED (서버 저장소 문제)
 */
public final class ParseFailureMapper {

	private ParseFailureMapper() {}

	public static ApiException toApiException(ParseResult result) {
		if (result.getFailureType() == ParseResult.FailureType.STORAGE) {
			return new ApiException(HttpStatus.INTERNAL_SERVER_ERROR, "STORAGE_FAILED", "파일 저장 중 오류가 발생했습니다.");
		}
		return new ApiException(HttpStatus.UNPROCESSABLE_ENTITY, "PARSE_FAILED", "PDF를 파싱할 수 없습니다.");
	}
}