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

    private PdfboxTableExtractor failing(boolean csv, boolean png, boolean emptyCsv) {
        return new PdfboxTableExtractor() {
            @Override String extractParentCsv(technology.tabula.ObjectExtractor oe,
                    technology.tabula.extractors.BasicExtractionAlgorithm basic,
                    dddan.paper_summary.parse.domain.layout.Caption caption,
                    dddan.paper_summary.parse.domain.layout.Box region) {
                if (csv) throw new IllegalArgumentException("simulated CSV failure");
                if (emptyCsv) return "";
                return super.extractParentCsv(oe, basic, caption, region);
            }
            @Override java.awt.image.BufferedImage renderPage(org.apache.pdfbox.rendering.PDFRenderer renderer,
                    int pageNumber) throws IOException {
                if (png) throw new IOException("simulated render failure");
                return super.renderPage(renderer, pageNumber);
            }
        };
    }

    @Test void csvExceptionKeepsPng() throws IOException {
        assertImageOnly(extract(failing(true, false, false)));
    }
    @Test void emptyCsvKeepsPng() throws IOException {
        assertImageOnly(extract(failing(false, false, true)));
    }
    private void assertImageOnly(List<TableAsset> tables) throws IOException {
        assertEquals(1, tables.size());
        assertNull(tables.get(0).getTablePath());
        assertNotNull(tables.get(0).getImagePath());
        assertNotNull(javax.imageio.ImageIO.read(Path.of(tables.get(0).getImagePath()).toFile()));
    }
    @Test void renderFailureKeepsCsv() throws IOException {
        var tables = extract(failing(false, true, false));
        assertEquals(1, tables.size());
        assertNull(tables.get(0).getImagePath());
        assertTrue(Files.readString(Path.of(tables.get(0).getTablePath())).contains("84.5"));
    }
    @Test void bothFailuresSkipTable() throws IOException {
        assertTrue(extract(failing(true, true, false)).isEmpty());
    }
    @Test void normalExtractionKeepsBoth() throws IOException {
        var tables = extract(new PdfboxTableExtractor());
        assertEquals(1, tables.size());
        assertTrue(Files.readString(Path.of(tables.get(0).getTablePath())).contains("84.5"));
        assertNotNull(javax.imageio.ImageIO.read(Path.of(tables.get(0).getImagePath()).toFile()));
    }
}
