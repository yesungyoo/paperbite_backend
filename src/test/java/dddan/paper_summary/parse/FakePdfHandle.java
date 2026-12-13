package dddan.paper_summary.parse;

import dddan.paper_summary.parse.domain.PdfHandle;
import dddan.paper_summary.parse.domain.model.PaperRef;

/**
 * ParseService 단위 테스트용 PDF 핸들 (실제 PDF 없이 추출기를 가짜로 대체할 때 사용)
 */
record FakePdfHandle(PaperRef ref) implements PdfHandle {

	@Override
	public int pageCount() {
		return 1;
	}

	@Override
	public void close() {
	}
}
