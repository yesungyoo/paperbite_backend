package dddan.paper_summary.parse.infra;

import dddan.paper_summary.parse.domain.PdfHandle;
import dddan.paper_summary.parse.domain.model.PaperRef;
import dddan.paper_summary.parse.domain.model.TableAsset;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDPageContentStream;
import org.apache.pdfbox.pdmodel.font.PDType1Font;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/**
 * 캡션 기준 표 추출(CSV + 이미지)을 직접 만든 PDF로 확인한다.
 */
class PdfboxTableExtractorTest {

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

	@Test
	@DisplayName("표 캡션마다 영역 안에서만 CSV를 만들고, 같은 영역의 이미지와 캡션 이름을 붙인다")
	void extractsCsvAndImagePerCaption() throws IOException {
		Path workDir = Files.createDirectories(tempDir.resolve("work"));
		PaperRef ref = PaperRef.builder().localPath(createPdf().toString()).workDir(workDir.toString()).build();

		List<TableAsset> tables;
		try (PdfHandle pdf = new PdfboxPdfOpener().open(ref)) {
			tables = new PdfboxTableExtractor().extract(pdf, new PdfboxLayoutExtractor().extract(pdf));
		}

		assertEquals(1, tables.size());
		TableAsset table = tables.get(0);
		assertEquals("Table 1", table.getCaption());

		String csv = Files.readString(Path.of(table.getTablePath()));
		assertTrue(csv.contains("Baseline"));
		assertTrue(csv.contains("84.5"));
		assertFalse(csv.contains("Results on the test set"));   // 캡션은 표 밖
		assertFalse(csv.contains("body paragraph"));            // 본문도 표 밖

		assertNotNull(table.getImagePath());
		assertTrue(Files.exists(Path.of(table.getImagePath())));
	}
}
