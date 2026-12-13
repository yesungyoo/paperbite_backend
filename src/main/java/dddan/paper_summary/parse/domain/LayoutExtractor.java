package dddan.paper_summary.parse.domain;

import dddan.paper_summary.common.error.DomainException;
import dddan.paper_summary.parse.domain.layout.DocumentLayout;

/**
 * 페이지 레이아웃(텍스트 줄, 캡션, 그래픽 객체, 본문 끝 위치)을 모으는 포트
 * - 표·그림을 캡션 기준으로 잘라내는 데 쓰인다.
 */
public interface LayoutExtractor {
	DocumentLayout extract(PdfHandle pdf) throws DomainException;
}
