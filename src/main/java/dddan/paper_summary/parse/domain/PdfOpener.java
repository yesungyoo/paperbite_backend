package dddan.paper_summary.parse.domain;

import dddan.paper_summary.common.error.DomainException;
import dddan.paper_summary.parse.domain.model.PaperRef;

/**
 * PDF를 여는 포트
 * - 파일이 없거나 PDF로 읽을 수 없으면 DomainException (파싱 실패)
 */
public interface PdfOpener {
	PdfHandle open(PaperRef ref) throws DomainException;
}
