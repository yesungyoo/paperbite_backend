package dddan.paper_summary.parse.infra;

import dddan.paper_summary.parse.domain.PdfHandle;
import dddan.paper_summary.parse.domain.layout.*;
import dddan.paper_summary.parse.domain.model.PaperRef;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDPageContentStream;
import org.apache.pdfbox.pdmodel.font.PDType1Font;
import org.apache.pdfbox.pdmodel.graphics.image.LosslessFactory;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

import java.awt.image.BufferedImage;
import java.io.IOException;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/**
 * 레이아웃 수집(텍스트 줄, 캡션, 그래픽 객체, 본문 끝)을 직접 만든 PDF로 확인한다.
 * 좌표는 페이지 왼쪽 위 원점 기준 (PDF 높이 792pt → PDF y=700 은 top 92 부근)
 */
class PdfboxLayoutExtractorTest {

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
	 * 1쪽: 도형 + Figure 1 캡션, 가로선 + Table 1 캡션, 본문 언급 줄, 나란히 놓인 Figure 2·3 캡션, 이미지
	 * 2쪽: References 줄, 그 뒤 Figure 4 캡션
	 */
	private Path createPdf() throws IOException {
		Path path = tempDir.resolve("layout.pdf");
		try (PDDocument doc = new PDDocument()) {
			PDPage p1 = new PDPage();
			PDPage p2 = new PDPage();
			doc.addPage(p1);
			doc.addPage(p2);

			BufferedImage img = new BufferedImage(50, 50, BufferedImage.TYPE_INT_RGB);
			var image = LosslessFactory.createFromImage(doc, img);

			try (PDPageContentStream cs = new PDPageContentStream(doc, p1)) {
				cs.addRect(72, 600, 200, 100);       // 도형: top 92 ~ bottom 192
				cs.stroke();
				text(cs, 72, 585, "Figure 1: A test figure.");

				cs.moveTo(72, 500);                  // 가로선: y=292
				cs.lineTo(300, 500);
				cs.stroke();
				text(cs, 72, 510, "Table 1. Test results.");
				text(cs, 72, 470, "Table 2 shows the results in detail.");   // 본문 언급, 캡션 아님

				text(cs, 72, 400, "Figure 2: Left caption.");
				text(cs, 320, 400, "Figure 3: Right caption.");             // 같은 높이에 나란히

				cs.drawImage(image, 400, 600, 100, 50);   // 이미지: x 400~500, top 142 ~ bottom 192
			}
			try (PDPageContentStream cs = new PDPageContentStream(doc, p2)) {
				text(cs, 72, 700, "References");
				text(cs, 72, 650, "Figure 4: After references.");
			}
			doc.save(path.toFile());
		}
		return path;
	}

	private DocumentLayout extract(Path pdf) {
		PaperRef ref = PaperRef.builder().localPath(pdf.toString()).build();
		try (PdfHandle handle = new PdfboxPdfOpener().open(ref)) {
			return new PdfboxLayoutExtractor().extract(handle);
		}
	}

	@Test
	@DisplayName("본문 캡션만 순서대로 찾고, 나란히 놓인 캡션도 따로 찾는다")
	void findsBodyCaptions() throws IOException {
		DocumentLayout layout = extract(createPdf());

		List<String> names = layout.bodyCaptions().stream().map(Caption::name).toList();
		assertEquals(List.of("Figure 1", "Table 1", "Figure 2", "Figure 3"), names);
		assertEquals(1, layout.bodyCaptionCount(CaptionKind.TABLE));
		assertEquals(3, layout.bodyCaptionCount(CaptionKind.FIGURE));
	}

	@Test
	@DisplayName("References 줄을 본문 끝으로 기록하고, 그 뒤 캡션은 본문에서 뺀다")
	void recordsBodyEnd() throws IOException {
		DocumentLayout layout = extract(createPdf());

		assertTrue(layout.bodyEnd().isPresent());
		assertEquals(2, layout.bodyEnd().get().pageNumber());
		assertEquals(1, layout.pages().get(1).captions().size());   // Figure 4는 수집은 되지만
		assertFalse(layout.bodyCaptions().stream().anyMatch(c -> c.label().equals("4")));   // 본문은 아님
	}

	@Test
	@DisplayName("그려진 도형·선·이미지를 페이지 좌표(왼쪽 위 원점)로 수집한다")
	void collectsGraphics() throws IOException {
		PageLayout page = extract(createPdf()).pages().get(0);

		Graphic shape = page.graphics().stream().filter(g -> g.kind() == GraphicKind.SHAPE).findFirst().orElseThrow();
		assertEquals(72, shape.box().x0(), 1);
		assertEquals(92, shape.box().top(), 1);
		assertEquals(192, shape.box().bottom(), 1);

		Graphic line = page.graphics().stream().filter(g -> g.kind() == GraphicKind.LINE).findFirst().orElseThrow();
		assertEquals(292, line.box().top(), 1);

		Graphic image = page.graphics().stream().filter(g -> g.kind() == GraphicKind.IMAGE).findFirst().orElseThrow();
		assertEquals(400, image.box().x0(), 1);
		assertEquals(142, image.box().top(), 1);

		// 도형은 Figure 1 캡션 바로 위에 있다 (텍스트와 그래픽 좌표 기준이 같음)
		Caption figure1 = page.captions().get(0);
		assertTrue(shape.box().bottom() < figure1.box().top());
		assertTrue(figure1.box().top() - shape.box().bottom() < 15);
	}

	@ParameterizedTest(name = "{0} → {1} {2}")
	@DisplayName("캡션 형식: 번호 뒤에 ':' 또는 '.'이 오면 캡션")
	@CsvSource(delimiter = '|', value = {
		"Table 1: Results on WMT.|TABLE|1",
		"Table 1. Architectures for ImageNet.|TABLE|1",
		"Figure 2.1: Zero-shot, one-shot and few-shot.|FIGURE|2.1",
		"Figure G.12: Formatted dataset example.|FIGURE|G.12",
		"Table C.1: Overlap statistics.|TABLE|C.1",
		"Fig. 3: Training curves.|FIGURE|3"
	})
	void recognizesCaption(String text, CaptionKind kind, String label) {
		Caption caption = PdfboxLayoutExtractor.toCaption(new TextLine(1, text, new Box(0, 0, 1, 1)));

		assertNotNull(caption);
		assertEquals(kind, caption.kind());
		assertEquals(label, caption.label());
	}

	@ParameterizedTest
	@DisplayName("본문에서 표·그림을 언급하는 줄은 캡션이 아니다")
	@ValueSource(strings = {
		"Table 2 shows the results.",
		"Table 2.1 shows the sizes of our models.",
		"Figure 3 illustrates the architecture.",
		"Fig. 4 shows a typical example.",
		"Tables 1 and 2 compare the models.",
		"see Figure 2. The next step"
	})
	void ignoresInTextMention(String text) {
		assertNull(PdfboxLayoutExtractor.toCaption(new TextLine(1, text, new Box(0, 0, 1, 1))));
	}

	@Test
	@DisplayName("논문 대부분이 쓰는 구분 기호와 다른 후보는 본문 줄로 보고 빼며, 같은 번호의 실제 캡션을 남긴다")
	void dropsCandidatesWithMinorityDelimiter() {
		List<TextLine> page1 = List.of(
			new TextLine(1, "Table 1: Results.", new Box(0, 10, 1, 11)),
			new TextLine(1, "Table 2: More results.", new Box(0, 20, 1, 21)),
			new TextLine(1, "Table 4. In this table, we report the average.", new Box(0, 30, 1, 31)));
		List<TextLine> page2 = List.of(
			new TextLine(2, "Table 3: Ablation.", new Box(0, 10, 1, 11)),
			new TextLine(2, "Table 4: Model size.", new Box(0, 20, 1, 21)),
			new TextLine(2, "Figure 1: Overview.", new Box(0, 30, 1, 31)));

		var selected = PdfboxLayoutExtractor.selectCaptions(java.util.Map.of(1, page1, 2, page2), 2);

		assertEquals(List.of("Table 1", "Table 2"), selected.get(1).stream().map(Caption::name).toList());
		assertEquals(List.of("Table 3", "Table 4", "Figure 1"), selected.get(2).stream().map(Caption::name).toList());
	}

	@Test
	@DisplayName("선으로 그린 사각형만 테두리 사각형으로 기록하고, 채운 사각형과 선은 기록하지 않는다")
	void recordsOnlyStrokedRectangleSubpaths() throws IOException {
		Path path = tempDir.resolve("rectangle-paths.pdf");
		try (PDDocument doc = new PDDocument()) {
			PDPage page = new PDPage();
			doc.addPage(page);
			try (PDPageContentStream cs = new PDPageContentStream(doc, page)) {
				cs.addRect(72, 600, 150, 30);   // 선으로 그린 사각형
				cs.stroke();
				cs.addRect(72, 500, 150, 30);   // 채운 사각형
				cs.fill();
				cs.moveTo(72, 400);             // 선
				cs.lineTo(222, 400);
				cs.stroke();
			}
			doc.save(path.toFile());
		}

		List<Graphic> graphics = extract(path).pages().get(0).graphics();

		assertEquals(3, graphics.size());
		Graphic strokedRect = graphics.get(0);
		assertEquals(GraphicKind.SHAPE, strokedRect.kind());
		assertEquals(List.of(strokedRect.box()), strokedRect.strokedRectangles());
		assertTrue(graphics.get(1).strokedRectangles().isEmpty());
		assertTrue(graphics.get(2).strokedRectangles().isEmpty());
	}

	@Test
	@DisplayName("클리핑으로 잘린 이미지는 보이는 영역만 기록하고, 클리핑은 상태 복원 뒤 풀린다")
	void recordsVisibleImageArea() throws IOException {
		Path path = tempDir.resolve("clipped-image.pdf");
		try (PDDocument doc = new PDDocument()) {
			PDPage page = new PDPage();
			doc.addPage(page);
			var image = LosslessFactory.createFromImage(doc, new BufferedImage(50, 50, BufferedImage.TYPE_INT_RGB));
			try (PDPageContentStream cs = new PDPageContentStream(doc, page)) {
				cs.saveGraphicsState();
				cs.addRect(100, 600, 200, 100);      // 보이는 영역: top 92 ~ bottom 192
				cs.clip();
				cs.drawImage(image, 100, 400, 200, 300);   // 그려진 영역: top 92 ~ bottom 392
				cs.restoreGraphicsState();
				cs.drawImage(image, 100, 300, 50, 50);     // 클리핑 밖: top 442 ~ bottom 492
			}
			doc.save(path.toFile());
		}

		List<Graphic> graphics = extract(path).pages().get(0).graphics();

		assertEquals(2, graphics.size());
		assertEquals(192, graphics.get(0).box().bottom(), 0.5);
		assertEquals(492, graphics.get(1).box().bottom(), 0.5);
	}

	@Test
	@DisplayName("아주 얇은 이미지는 선으로 기록한다 (이미지로 그린 표 괘선)")
	void recordsThinImageAsLine() throws IOException {
		Path path = tempDir.resolve("image-rule.pdf");
		try (PDDocument doc = new PDDocument()) {
			PDPage page = new PDPage();
			doc.addPage(page);
			var image = LosslessFactory.createFromImage(doc, new BufferedImage(1, 1, BufferedImage.TYPE_INT_RGB));
			try (PDPageContentStream cs = new PDPageContentStream(doc, page)) {
				cs.drawImage(image, 100, 600, 300, 0.5f);   // 가로 괘선
				cs.drawImage(image, 100, 500, 0.5f, 40);    // 세로 괘선
				cs.drawImage(image, 100, 300, 50, 50);      // 보통 이미지
			}
			doc.save(path.toFile());
		}

		List<Graphic> graphics = extract(path).pages().get(0).graphics();

		assertEquals(List.of(GraphicKind.LINE, GraphicKind.LINE, GraphicKind.IMAGE),
			graphics.stream().map(Graphic::kind).toList());
	}
}
