package dddan.paper_summary.parse.domain;

import dddan.paper_summary.parse.domain.error.DomainException;
import dddan.paper_summary.parse.domain.model.PaperRef;

import java.util.Set;

/**
 * 수식이 있는 페이지를 찾는 포트
 * - 결과 페이지 번호는 PageImageExtractor로 렌더링해 AI 수식 분석(formula_pages)에 사용한다.
 */
public interface FormulaPageDetector {

	/**
	 * @return 수식이 있는 페이지 번호 (1부터)
	 */
	Set<Integer> detect(PaperRef ref) throws DomainException;
}