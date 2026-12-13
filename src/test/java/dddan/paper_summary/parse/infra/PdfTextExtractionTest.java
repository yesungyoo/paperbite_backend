package dddan.paper_summary.parse.infra;

import dddan.paper_summary.parse.domain.PdfHandle;
import dddan.paper_summary.parse.domain.layout.DocumentLayout;
import dddan.paper_summary.parse.domain.model.PaperRef;
import dddan.paper_summary.parse.domain.model.SectionAsset;
import dddan.paper_summary.parse.domain.model.TextAsset;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDPageContentStream;
import org.apache.pdfbox.pdmodel.font.PDType1Font;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/**
 * PDFBox로 테스트용 PDF를 직접 만들어
 * 텍스트 추출 → 섹션 분리 → 섹션 시작 페이지 탐지 흐름을 확인한다.
 * (외부 PDF 파일 없이 어느 환경에서든 실행 가능)
 */
class PdfTextExtractionTest {

	@TempDir
	Path tempDir;

	/** 페이지별 줄 목록으로 단순한 1단 PDF를 만든다 */
	private Path createPdf(List<List<String>> pages) throws IOException {
		Path pdf = tempDir.resolve("sample.pdf");
		try (PDDocument doc = new PDDocument()) {
			for (List<String> lines : pages) {
				PDPage page = new PDPage();
				doc.addPage(page);
				try (PDPageContentStream cs = new PDPageContentStream(doc, page)) {
					cs.beginText();
					cs.setFont(PDType1Font.HELVETICA, 12);
					cs.setLeading(16f);
					cs.newLineAtOffset(72, 720);
					for (String line : lines) {
						cs.showText(line);
						cs.newLine();
					}
					cs.endText();
				}
			}
			doc.save(pdf.toFile());
		}
		return pdf;
	}

	@Test
	@DisplayName("PDF에서 텍스트를 추출해 섹션을 나누고 섹션 시작 페이지를 찾는다")
	void extractsTextAndDetectsSections() throws Exception {
		Path pdf = createPdf(List.of(
			List.of("Sample Paper Title", "1 Introduction", "This is the introduction."),
			List.of("2 Method", "This is the method.")
		));
		PaperRef ref = PaperRef.builder().localPath(pdf.toString()).build();

		// 1) 텍스트·레이아웃 추출
		TextAsset text;
		DocumentLayout layout;
		try (PdfHandle handle = new PdfboxPdfOpener().open(ref)) {
			text = new PdfboxTextExtractor().extract(handle);
			layout = new PdfboxLayoutExtractor().extract(handle);
		}
		assertEquals(2, text.getPageCount());
		assertTrue(text.getPageTexts().get(0).contains("1 Introduction"));
		assertTrue(text.getPageTexts().get(1).contains("2 Method"));

		// 2) 섹션 분리
		List<SectionAsset> sections = new RuleBasedSectionTextExtractor().extract(ref, text, layout);
		assertEquals(2, sections.size());
		assertEquals("1 Introduction", sections.get(0).getTitle());
		assertEquals("2 Method", sections.get(1).getTitle());

		// 3) 섹션 시작 페이지 (섹션을 나눌 때 함께 기록됨)
		assertEquals(1, sections.get(0).getStartPage());
		assertEquals(2, sections.get(1).getStartPage());
	}
}