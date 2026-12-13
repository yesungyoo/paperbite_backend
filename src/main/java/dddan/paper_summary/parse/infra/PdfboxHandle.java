package dddan.paper_summary.parse.infra;

import dddan.paper_summary.parse.domain.PdfHandle;
import dddan.paper_summary.parse.domain.model.PaperRef;
import lombok.extern.slf4j.Slf4j;
import org.apache.pdfbox.pdmodel.PDDocument;

import java.io.IOException;

/**
 * PDFBox로 연 PDF 문서 (PdfHandle의 PDFBox 구현)
 * - infra 추출기는 document(pdf)로 PDDocument를 꺼내 쓴다.
 * - 추출기는 문서를 닫지 않는다. (Tabula ObjectExtractor.close()도 문서를 닫으므로 호출하지 않는다)
 */
@Slf4j
public final class PdfboxHandle implements PdfHandle {

	private final PDDocument document;
	private final PaperRef ref;

	PdfboxHandle(PDDocument document, PaperRef ref) {
		this.document = document;
		this.ref = ref;
	}

	/** PdfHandle에서 PDDocument를 꺼낸다. 다른 구현이면 프로그래밍 오류 */
	public static PDDocument document(PdfHandle pdf) {
		if (pdf instanceof PdfboxHandle handle) {
			return handle.document;
		}
		throw new IllegalArgumentException("PdfboxHandle이 아님: " + (pdf == null ? "null" : pdf.getClass()));
	}

	@Override
	public PaperRef ref() {
		return ref;
	}

	@Override
	public int pageCount() {
		return document.getNumberOfPages();
	}

	@Override
	public void close() {
		try {
			document.close();
		} catch (IOException e) {
			log.warn("[PARSE] PDF close failed: {}", ref.getLocalPath(), e);
		}
	}
}
