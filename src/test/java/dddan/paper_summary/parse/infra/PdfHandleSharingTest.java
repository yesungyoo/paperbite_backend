package dddan.paper_summary.parse.infra;

import dddan.paper_summary.common.error.DomainException;
import dddan.paper_summary.parse.domain.PdfHandle;
import dddan.paper_summary.parse.domain.model.FigureAsset;
import dddan.paper_summary.parse.domain.model.PageImageAsset;
import dddan.paper_summary.parse.domain.model.PaperRef;
import dddan.paper_summary.parse.domain.model.TextAsset;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDPageContentStream;
import org.apache.pdfbox.pdmodel.font.PDType1Font;
import org.apache.pdfbox.pdmodel.graphics.image.LosslessFactory;
import org.apache.pdfbox.pdmodel.graphics.image.PDImageXObject;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

/**
 * 한 번 연 PDF(PdfHandle)를 모든 추출기가 이어서 써도 문서가 닫히지 않는지 확인한다.
 * - 특히 표 추출(Tabula)이 문서를 닫으면 뒤의 추출기가 실패한다.
 */
class PdfHandleSharingTest {

	@TempDir
	Path tempDir;

	/** 텍스트 2줄과 100x100 이미지 하나가 있는 1페이지 PDF */
	private Path createPdf() throws Exception {
		Path pdf = tempDir.resolve("sample.pdf");
		try (PDDocument doc = new PDDocument()) {
			PDPage page = new PDPage();
			doc.addPage(page);

			BufferedImage img = new BufferedImage(100, 100, BufferedImage.TYPE_INT_RGB);
			Graphics2D g = img.createGraphics();
			g.setColor(Color.BLUE);
			g.fillRect(0, 0, 100, 100);
			g.dispose();
			PDImageXObject image = LosslessFactory.createFromImage(doc, img);

			try (PDPageContentStream cs = new PDPageContentStream(doc, page)) {
				cs.beginText();
				cs.setFont(PDType1Font.HELVETICA, 12);
				cs.newLineAtOffset(72, 720);
				cs.showText("1 Introduction");
				cs.endText();
				cs.drawImage(image, 72, 500, 100, 100);
			}
			doc.save(pdf.toFile());
		}
		return pdf;
	}

	@Test
	@DisplayName("표 추출 뒤에도 같은 문서로 텍스트·그림·수식·렌더링을 이어서 할 수 있다")
	void extractorsShareOneDocument() throws Exception {
		Path workDir = Files.createDirectory(tempDir.resolve("work"));
		PaperRef ref = PaperRef.builder()
			.localPath(createPdf().toString())
			.workDir(workDir.toString())
			.build();

		try (PdfHandle pdf = new PdfboxPdfOpener().open(ref)) {
			// 표 추출을 먼저 실행 (Tabula가 문서를 닫으면 아래가 모두 실패)
			new PdfboxTableExtractor().extract(pdf, new PdfboxLayoutExtractor().extract(pdf));

			TextAsset text = new PdfboxTextExtractor().extract(pdf);
			List<FigureAsset> figures = new PdfboxFigureExtractor().extract(pdf, new PdfboxLayoutExtractor().extract(pdf));
			Set<Integer> formulaPages = new PdfboxFormulaPageDetector().detect(pdf);
			List<PageImageAsset> pages = new PdfboxPageImageExtractor().render(pdf, Set.of(1));

			assertEquals(1, pdf.pageCount());
			assertTrue(text.getFullText().contains("1 Introduction"));
			assertEquals(1, figures.size());
			assertTrue(formulaPages.isEmpty());
			assertEquals(1, pages.size());
			assertTrue(Files.exists(Path.of(pages.get(0).getImagePath())));
		}
	}

	@Test
	@DisplayName("PDF가 아닌 파일은 열 때 DomainException")
	void openFailsForNonPdf() throws Exception {
		Path notPdf = Files.writeString(tempDir.resolve("a.pdf"), "not a pdf");
		PaperRef ref = PaperRef.builder().localPath(notPdf.toString()).build();

		assertThrows(DomainException.class, () -> new PdfboxPdfOpener().open(ref));
	}

	@Test
	@DisplayName("파일이 없으면 열 때 DomainException")
	void openFailsForMissingFile() {
		PaperRef ref = PaperRef.builder().localPath(tempDir.resolve("none.pdf").toString()).build();

		assertThrows(DomainException.class, () -> new PdfboxPdfOpener().open(ref));
	}
}
