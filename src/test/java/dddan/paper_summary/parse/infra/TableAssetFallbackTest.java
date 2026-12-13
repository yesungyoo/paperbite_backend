package dddan.paper_summary.parse.infra;

import dddan.paper_summary.parse.domain.PdfHandle;
import dddan.paper_summary.parse.domain.layout.Box;
import dddan.paper_summary.parse.domain.layout.Caption;
import dddan.paper_summary.parse.domain.model.PaperRef;
import dddan.paper_summary.parse.domain.model.TableAsset;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDPageContentStream;
import org.apache.pdfbox.pdmodel.font.PDType1Font;
import org.apache.pdfbox.rendering.PDFRenderer;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import technology.tabula.ObjectExtractor;
import technology.tabula.extractors.BasicExtractionAlgorithm;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/**
 * 표 CSV와 이미지 중 하나가 실패해도 다른 하나는 남는지 확인한다.
 * CSV 추출과 페이지 렌더링을 일부러 실패시키는 하위 클래스로 시험한다.
 */
class TableAssetFallbackTest {

	@TempDir
	Path tempDir;

	private static void text(PDPageContentStream cs, float x, float y, String s) throws IOException {
		cs.beginText();
		cs.setFont(PDType1Font.HELVETICA, 10);
		cs.newLineAtOffset(x, y);
		cs.showText(s);
		cs.endText();
	}

	private static void rule(PDPageContentStream cs, float y) throws IOException {
		cs.moveTo(100, y);
		cs.lineTo(400, y);
		cs.stroke();
	}

	/** 세로선 없이 가로선 세 개로 된 표 + 아래 캡션, 표 아래 본문 문단 */
	private Path createPdf() throws IOException {
		Path path = tempDir.resolve("table.pdf");
		try (PDDocument doc = new PDDocument()) {
			PDPage page = new PDPage();
			doc.addPage(page);
			try (PDPageContentStream cs = new PDPageContentStream(doc, page)) {
				rule(cs, 700);
				text(cs, 110, 688, "Model");
				text(cs, 300, 688, "Score");
				rule(cs, 682);
				text(cs, 110, 668, "Baseline");
				text(cs, 300, 668, "71.2");
				text(cs, 110, 654, "Ours");
				text(cs, 300, 654, "84.5");
				rule(cs, 648);
				text(cs, 72, 635, "Table 1: Results on the test set.");
				text(cs, 72, 600, "The body paragraph continues below the table and is not part of it.");
			}
			doc.save(path.toFile());
		}
		return path;
	}

	private List<TableAsset> extract(PdfboxTableExtractor extractor) throws IOException {
		Path workDir = Files.createDirectories(tempDir.resolve("work"));
		PaperRef ref = PaperRef.builder().localPath(createPdf().toString()).workDir(workDir.toString()).build();
		try (PdfHandle pdf = new PdfboxPdfOpener().open(ref)) {
			return extractor.extract(pdf, new PdfboxLayoutExtractor().extract(pdf));
		}
	}

	/**
	 * 실패를 흉내 내는 추출기
	 * @param csvThrows  CSV 추출 중 예외
	 * @param renderThrows 페이지 렌더링 중 예외
	 * @param csvEmpty   CSV가 비어서 나옴
	 */
	private PdfboxTableExtractor failing(boolean csvThrows, boolean renderThrows, boolean csvEmpty) {
		return new PdfboxTableExtractor() {
			@Override
			String extractParentCsv(ObjectExtractor oe, BasicExtractionAlgorithm basic, Caption caption, Box region) {
				if (csvThrows) throw new IllegalArgumentException("simulated CSV failure");
				if (csvEmpty) return "";
				return super.extractParentCsv(oe, basic, caption, region);
			}

			@Override
			BufferedImage renderPage(PDFRenderer renderer, int pageNumber) throws IOException {
				if (renderThrows) throw new IOException("simulated render failure");
				return super.renderPage(renderer, pageNumber);
			}
		};
	}

	private void assertImageOnly(List<TableAsset> tables) throws IOException {
		assertEquals(1, tables.size());
		TableAsset table = tables.get(0);
		assertNull(table.getTablePath());
		assertNotNull(table.getImagePath());
		assertNotNull(ImageIO.read(Path.of(table.getImagePath()).toFile()));
	}

	@Test
	@DisplayName("CSV 추출 중 예외가 나도 표 이미지는 남긴다")
	void csvExceptionKeepsPng() throws IOException {
		assertImageOnly(extract(failing(true, false, false)));
	}

	@Test
	@DisplayName("CSV가 비어 있어도 표 이미지는 남긴다")
	void emptyCsvKeepsPng() throws IOException {
		assertImageOnly(extract(failing(false, false, true)));
	}

	@Test
	@DisplayName("페이지 렌더링이 실패해도 CSV는 남긴다")
	void renderFailureKeepsCsv() throws IOException {
		List<TableAsset> tables = extract(failing(false, true, false));

		assertEquals(1, tables.size());
		assertNull(tables.get(0).getImagePath());
		assertTrue(Files.readString(Path.of(tables.get(0).getTablePath())).contains("84.5"));
	}

	@Test
	@DisplayName("CSV와 이미지가 모두 실패하면 표를 결과에서 뺀다")
	void bothFailuresSkipTable() throws IOException {
		assertTrue(extract(failing(true, true, false)).isEmpty());
	}

	@Test
	@DisplayName("실패가 없으면 CSV와 이미지를 모두 남긴다")
	void normalExtractionKeepsBoth() throws IOException {
		List<TableAsset> tables = extract(new PdfboxTableExtractor());

		assertEquals(1, tables.size());
		assertTrue(Files.readString(Path.of(tables.get(0).getTablePath())).contains("84.5"));
		assertNotNull(ImageIO.read(Path.of(tables.get(0).getImagePath()).toFile()));
	}
}
