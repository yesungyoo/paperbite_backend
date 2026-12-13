package dddan.paper_summary.parse.infra;

import dddan.paper_summary.common.error.DomainException;
import dddan.paper_summary.parse.domain.PdfHandle;
import dddan.paper_summary.parse.domain.PdfOpener;
import dddan.paper_summary.parse.domain.model.PaperRef;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.springframework.stereotype.Component;

import java.io.File;
import java.io.IOException;

/**
 * PDFBox로 PDF를 여는 구현체
 * - 요청마다 한 번 열고, 모든 추출기가 같은 문서를 사용한다.
 */
@Component
public class PdfboxPdfOpener implements PdfOpener {

	@Override
	public PdfHandle open(PaperRef ref) throws DomainException {
		File pdf = PdfboxCommon.requireExistingPdf(ref);
		try {
			return new PdfboxHandle(PDDocument.load(pdf), ref);
		} catch (IOException e) {
			throw new DomainException("PDF_OPEN_FAILED: " + e.getMessage(), e);
		}
	}
}
