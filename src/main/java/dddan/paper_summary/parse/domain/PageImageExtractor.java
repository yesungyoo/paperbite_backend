package dddan.paper_summary.parse.domain;

import dddan.paper_summary.parse.domain.error.DomainException;
import dddan.paper_summary.parse.domain.model.PaperRef;
import dddan.paper_summary.parse.domain.model.PageImageAsset;

import java.util.List;
import java.util.Set;

/**
 * PDF의 지정한 페이지를 이미지로 렌더링하는 포트
 * - 어떤 페이지를 렌더링할지는 호출하는 쪽이 정한다.
 *   (현재: 수식 페이지 / 이후: 표·그림 잘라내기 대상 페이지 등)
 */
public interface PageImageExtractor {

	/**
	 * @param pageNumbers 렌더링할 페이지 번호 (1부터)
	 */
	List<PageImageAsset> render(PaperRef ref, Set<Integer> pageNumbers) throws DomainException;
}