package dddan.paper_summary.parse.infra;

import dddan.paper_summary.parse.domain.PdfHandle;
import dddan.paper_summary.parse.domain.model.FigureAsset;
import dddan.paper_summary.parse.domain.model.PaperRef;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDPageContentStream;
import org.apache.pdfbox.pdmodel.font.PDType1Font;
import org.apache.pdfbox.pdmodel.graphics.image.LosslessFactory;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/**
 * 캡션 기준 그림 잘라내기와, 캡션이 없을 때 이미지 객체 저장을 직접 만든 PDF로 확인한다.
 */
class PdfboxFigureExtractorTest {

	@TempDir
	Path tempDir;

	private static void text(PDPageContentStream cs, float x, float y, String s) throws IOException {
		cs.beginText();
		cs.setFont(PDType1Font.HELVETICA, 10);
		cs.newLineAtOffset(x, y);
		cs.showText(s);
		cs.endText();
	}

	/**
	 * 1쪽: 벡터 도형 그림(Figure 1), 이미지 두 장으로 된 그림(Figure 2)
	 * 2쪽: References 뒤 그림(Figure 3, 본문 아님)
	 */
	private Path createCaptionedPdf() throws IOException {
		Path path = tempDir.resolve("captioned.pdf");
		try (PDDocument doc = new PDDocument()) {
			PDPage p1 = new PDPage();
			PDPage p2 = new PDPage();
			doc.addPage(p1);
			doc.addPage(p2);
			var image = LosslessFactory.createFromImage(doc, new BufferedImage(100, 100, BufferedImage.TYPE_INT_RGB));

			try (PDPageContentStream cs = new PDPageContentStream(doc, p1)) {
				cs.addRect(100, 600, 200, 100);              // top 92 ~ bottom 192, 너비 200
				cs.stroke();
				text(cs, 72, 585, "Figure 1: A vector figure.");

				cs.drawImage(image, 100, 300, 80, 80);       // 왼쪽 패널
				cs.drawImage(image, 300, 300, 80, 80);       // 오른쪽 패널
				text(cs, 220, 285, "Figure 2: Two panels.");  // 가운데 정렬 캡션 (왼쪽 패널과는 가로로 안 겹침)
			}
			try (PDPageContentStream cs = new PDPageContentStream(doc, p2)) {
				text(cs, 72, 700, "References");
				cs.drawImage(image, 100, 500, 100, 100);
				text(cs, 72, 485, "Figure 3: After references.");
			}
			doc.save(path.toFile());
		}
		return path;
	}

	private List<FigureAsset> extract(Path pdfPath) throws IOException {
		Path workDir = Files.createDirectories(tempDir.resolve("work"));
		PaperRef ref = PaperRef.builder().localPath(pdfPath.toString()).workDir(workDir.toString()).build();
		try (PdfHandle pdf = new PdfboxPdfOpener().open(ref)) {
			return new PdfboxFigureExtractor().extract(pdf, new PdfboxLayoutExtractor().extract(pdf));
		}
	}

	@Test
	@DisplayName("본문 그림 캡션마다 한 장씩 잘라내고 캡션 이름을 붙인다")
	void cropsOnePerCaption() throws IOException {
		List<FigureAsset> figures = extract(createCaptionedPdf());

		assertEquals(List.of("Figure 1", "Figure 2"), figures.stream().map(FigureAsset::getCaption).toList());
		assertTrue(figures.stream().allMatch(f -> f.getPageNumber() == 1));

		// Figure 1: 도형 너비 200pt + 여백 → 150dpi에서 약 430px
		BufferedImage fig1 = ImageIO.read(Path.of(figures.get(0).getImagePath()).toFile());
		assertEquals(206 * 150 / 72.0, fig1.getWidth(), 4);

		// Figure 2: 두 패널(x 100~380)이 한 장에 → 약 595px
		BufferedImage fig2 = ImageIO.read(Path.of(figures.get(1).getImagePath()).toFile());
		assertEquals(286 * 150 / 72.0, fig2.getWidth(), 4);
	}

	@Test
	@DisplayName("그림 캡션이 없는 문서는 본문 페이지의 이미지 객체를 저장한다")
	void fallsBackToEmbeddedImages() throws IOException {
		Path path = tempDir.resolve("plain.pdf");
		try (PDDocument doc = new PDDocument()) {
			PDPage page = new PDPage();
			doc.addPage(page);
			var image = LosslessFactory.createFromImage(doc, new BufferedImage(100, 100, BufferedImage.TYPE_INT_RGB));
			try (PDPageContentStream cs = new PDPageContentStream(doc, page)) {
				cs.drawImage(image, 100, 500, 100, 100);
				text(cs, 72, 485, "An image without a caption.");
			}
			doc.save(path.toFile());
		}

		List<FigureAsset> figures = extract(path);

		assertEquals(1, figures.size());
		assertNull(figures.get(0).getCaption());
	}
}
