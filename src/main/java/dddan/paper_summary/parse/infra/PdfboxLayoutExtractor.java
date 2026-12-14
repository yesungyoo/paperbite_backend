package dddan.paper_summary.parse.infra;

import dddan.paper_summary.common.error.DomainException;
import dddan.paper_summary.parse.domain.LayoutExtractor;
import dddan.paper_summary.parse.domain.PdfHandle;
import dddan.paper_summary.parse.domain.layout.*;
import org.apache.pdfbox.contentstream.PDFGraphicsStreamEngine;
import org.apache.pdfbox.cos.COSName;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.common.PDRectangle;
import org.apache.pdfbox.pdmodel.font.PDFont;
import org.apache.pdfbox.pdmodel.font.PDFontDescriptor;
import org.apache.pdfbox.pdmodel.graphics.image.PDImage;
import org.apache.pdfbox.text.PDFTextStripper;
import org.apache.pdfbox.text.TextPosition;
import org.apache.pdfbox.util.Matrix;
import org.springframework.stereotype.Component;

import java.awt.geom.Area;
import java.awt.geom.Point2D;
import java.awt.geom.Rectangle2D;
import java.io.IOException;
import java.util.*;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

/**
 * PDFBox로 페이지 레이아웃을 모으는 구현체
 * - 텍스트 줄: 줄마다 텍스트와 영역, 글자 모양(크기·굵기, 섹션 제목 판단용)
 * - 캡션: "Table 3:", "Table 1.", "Figure 2.1:", "Figure G.12:" 처럼 번호 뒤에 ':' 또는 '.'이 오는 줄의 시작
 *   ("Table 2 shows ..." 같은 본문 언급은 번호 뒤에 구분자가 없어 제외)
 * - 그래픽 객체: 실제로 그려진 선·도형·이미지의 영역 (페이지 리소스에만 있고 그려지지 않은 이미지는 제외)
 * - 본문 끝: 첫 "References" 단독 줄 (섹션 분리와 같은 규칙)
 * 좌표는 페이지 왼쪽 위가 원점인 PDF 포인트 단위다.
 */
@Component
public class PdfboxLayoutExtractor implements LayoutExtractor {

	static final Pattern CAPTION_PATTERN = Pattern.compile(
		"^\\s*(Table|TABLE|Figure|FIGURE|Fig\\.)\\s*((?:[A-Z]\\.)?\\d+(?:\\.\\d+)?)\\s*([:.])(?:\\s|$)");

	/** SectionSplitter의 References 규칙과 같게 유지 */
	private static final Pattern REFERENCES_PATTERN =
		Pattern.compile("^\\s*references\\s*$", Pattern.CASE_INSENSITIVE);

	/** 후보의 이 비율 이상이 쓰는 구분 기호를 논문의 캡션 형식으로 봄 */
	private static final double DOMINANT_DELIMITER_RATIO = 0.8;

	/** 굵은 글꼴 이름 (CMBX: LaTeX 굵은 글꼴, Medi: Times 계열 굵은 글꼴) */
	private static final Pattern BOLD_FONT_PATTERN =
		Pattern.compile("Bold|BX|Black|Heavy|Semibold|Medi|Demi", Pattern.CASE_INSENSITIVE);

	/** 이 두께보다 얇으면 선으로 본다 (pt) */
	private static final float LINE_THICKNESS = 1.5f;

	/** 단어 사이가 이 간격(pt)보다 넓으면 다른 줄로 나눈다 (보통 단어 간격은 2~5pt) */
	private static final float WORD_GAP_SPLIT = 15f;

	/** 페이지 면적의 이 비율 이상인 도형은 배경으로 보고 제외 */
	private static final float BACKGROUND_RATIO = 0.8f;

	@Override
	public DocumentLayout extract(PdfHandle pdf) throws DomainException {
		PDDocument doc = PdfboxHandle.document(pdf);

		try {
			Map<Integer, List<TextLine>> linesByPage = collectLines(doc);

			Map<Integer, List<Caption>> captionsByPage = selectCaptions(linesByPage, doc.getNumberOfPages());
			List<PageLayout> pages = new ArrayList<>();
			DocumentLayout.Position bodyEnd = null;

			for (int i = 0; i < doc.getNumberOfPages(); i++) {
				int pageNumber = i + 1;
				PDPage page = doc.getPage(i);
				PDRectangle crop = page.getCropBox();

				List<TextLine> lines = linesByPage.getOrDefault(pageNumber, List.of());
				for (TextLine line : lines) {
					if (bodyEnd == null && REFERENCES_PATTERN.matcher(line.text()).matches()) {
						bodyEnd = new DocumentLayout.Position(pageNumber, line.box().top());
					}
				}

				GraphicsCollector collector = new GraphicsCollector(page, pageNumber);
				collector.processPage(page);

				pages.add(new PageLayout(pageNumber, crop.getWidth(), crop.getHeight(),
					lines, captionsByPage.getOrDefault(pageNumber, List.of()), collector.graphics));
			}

			return new DocumentLayout(pages, Optional.ofNullable(bodyEnd));

		} catch (IOException e) {
			throw new DomainException("PDF_LAYOUT_EXTRACT_FAILED: " + e.getMessage(), e);
		}
	}

	/**
	 * 캡션 후보 중 실제 캡션을 고른다.
	 * - 한 논문은 번호 뒤 구분 기호(':' 또는 '.')를 통일하므로, 표·그림 각각 후보의 대부분(80% 이상)이 쓰는 기호와
	 *   다른 후보는 본문에서 표·그림을 언급하며 줄이 시작된 경우로 보고 뺀다. ("Table 6. In this table, ...")
	 * - 같은 번호가 다시 나오면 처음 것만 남긴다.
	 */
	static Map<Integer, List<Caption>> selectCaptions(Map<Integer, List<TextLine>> linesByPage, int pageCount) {
		List<TextLine> candidates = new ArrayList<>();
		for (int p = 1; p <= pageCount; p++) {
			for (TextLine line : linesByPage.getOrDefault(p, List.of())) {
				if (toCaption(line) != null) candidates.add(line);
			}
		}

		// 표·그림 각각 가장 많이 쓰는 구분 기호 (표와 그림의 형식이 다른 논문도 있음)
		Map<CaptionKind, Character> dominant = new EnumMap<>(CaptionKind.class);
		for (CaptionKind kind : CaptionKind.values()) {
			List<TextLine> ofKind = candidates.stream().filter(l -> toCaption(l).kind() == kind).toList();
			ofKind.stream()
				.collect(Collectors.groupingBy(PdfboxLayoutExtractor::delimiter, Collectors.counting()))
				.entrySet().stream()
				.filter(e -> e.getValue() >= ofKind.size() * DOMINANT_DELIMITER_RATIO)
				.findFirst()
				.ifPresent(e -> dominant.put(kind, e.getKey()));
		}

		Map<Integer, List<Caption>> result = new HashMap<>();
		Set<String> seen = new HashSet<>();
		for (TextLine line : candidates) {
			Caption caption = toCaption(line);
			Character expected = dominant.get(caption.kind());
			if (expected != null && delimiter(line) != expected) continue;
			if (seen.add(caption.name())) {
				result.computeIfAbsent(caption.pageNumber(), k -> new ArrayList<>()).add(caption);
			}
		}
		return result;
	}

	/** 캡션 번호 뒤 구분 기호 */
	private static char delimiter(TextLine line) {
		Matcher m = CAPTION_PATTERN.matcher(line.text());
		return m.find() ? m.group(3).charAt(0) : ' ';
	}

	/** 줄 텍스트가 캡션으로 시작하면 Caption, 아니면 null */
	static Caption toCaption(TextLine line) {
		Matcher m = CAPTION_PATTERN.matcher(line.text());
		if (!m.find()) return null;
		CaptionKind kind = m.group(1).toUpperCase(Locale.ROOT).startsWith("TABLE")
			? CaptionKind.TABLE : CaptionKind.FIGURE;
		return new Caption(line.pageNumber(), kind, m.group(2), line.box());
	}

	private static boolean isBold(TextPosition p) {
		PDFont font = p.getFont();
		if (font == null) return false;
		String name = font.getName();
		if (name != null && BOLD_FONT_PATTERN.matcher(name).find()) return true;
		PDFontDescriptor descriptor = font.getFontDescriptor();
		return descriptor != null && (descriptor.isForceBold() || descriptor.getFontWeight() >= 600);
	}

	/** 페이지별 텍스트 줄 (콘텐츠 순서대로, 2단 논문은 컬럼별로 나뉜 줄이 나온다) */
	private Map<Integer, List<TextLine>> collectLines(PDDocument doc) throws IOException {
		Map<Integer, List<TextLine>> result = new HashMap<>();

		PDFTextStripper stripper = new PDFTextStripper() {
			// writeString은 단어 단위로 불리므로 줄 구분자가 나올 때까지 단어를 모은다
			private final List<String> words = new ArrayList<>();
			private final List<List<TextPosition>> wordPositions = new ArrayList<>();

			@Override
			protected void writeString(String word, List<TextPosition> positions) {
				if (positions.isEmpty()) return;
				words.add(word);
				wordPositions.add(new ArrayList<>(positions));
			}

			@Override
			protected void writeLineSeparator() {
				flush();
			}

			@Override
			protected void endPage(PDPage page) throws IOException {
				flush();
				super.endPage(page);
			}

			/** 모은 단어를 줄로 만든다. 단어 사이가 크게 벌어지면(나란히 놓인 캡션, 컬럼 등) 다른 줄로 나눈다 */
			private void flush() {
				int start = 0;
				for (int i = 1; i <= words.size(); i++) {
					boolean split = (i == words.size()) || gap(wordPositions.get(i - 1), wordPositions.get(i)) > WORD_GAP_SPLIT;
					if (split) {
						addLine(start, i);
						start = i;
					}
				}
				words.clear();
				wordPositions.clear();
			}

			/** 줄의 글자 모양: 가장 큰 글자 크기와, 글자의 절반 넘게 굵은 글꼴인지 */
			private TextStyle style(int from, int to) {
				float size = 0;
				int chars = 0;
				int boldChars = 0;
				for (int w = from; w < to; w++) {
					for (TextPosition p : wordPositions.get(w)) {
						size = Math.max(size, p.getFontSizeInPt());
						chars++;
						if (isBold(p)) boldChars++;
					}
				}
				return new TextStyle(size, boldChars * 2 > chars);
			}

			private float gap(List<TextPosition> left, List<TextPosition> right) {
				TextPosition last = left.get(left.size() - 1);
				return right.get(0).getXDirAdj() - (last.getXDirAdj() + last.getWidthDirAdj());
			}

			private void addLine(int from, int to) {
				String line = String.join(" ", words.subList(from, to)).trim();
				if (line.isEmpty()) return;

				float x0 = Float.MAX_VALUE, top = Float.MAX_VALUE, x1 = -Float.MAX_VALUE, bottom = -Float.MAX_VALUE;
				for (int w = from; w < to; w++) {
					for (TextPosition p : wordPositions.get(w)) {
						x0 = Math.min(x0, p.getXDirAdj());
						x1 = Math.max(x1, p.getXDirAdj() + p.getWidthDirAdj());
						top = Math.min(top, p.getYDirAdj() - p.getHeightDir());
						bottom = Math.max(bottom, p.getYDirAdj());
					}
				}
				int pageNumber = getCurrentPageNo();
				result.computeIfAbsent(pageNumber, k -> new ArrayList<>())
					.add(new TextLine(pageNumber, line, new Box(x0, top, x1, bottom), style(from, to)));
			}
		};
		stripper.setSortByPosition(false);
		stripper.getText(doc);
		return result;
	}

	/**
	 * 페이지의 그래픽 객체(선·도형·이미지) 영역 수집
	 * - 경로는 칠하거나 그을 때(stroke/fill)만 기록하고, 클리핑만 하는 경로는 버린다.
	 */
	private static final class GraphicsCollector extends PDFGraphicsStreamEngine {

		private final int pageNumber;
		private final float cropLeft;
		private final float cropTop;
		private final float pageArea;
		private final List<Graphic> graphics = new ArrayList<>();

		private float minX, minY, maxX, maxY;
		private boolean hasPath;
		private final List<Box> rectangles = new ArrayList<>();   // 현재 경로의 사각형들
		private final Point2D.Float current = new Point2D.Float();

		GraphicsCollector(PDPage page, int pageNumber) {
			super(page);
			this.pageNumber = pageNumber;
			PDRectangle crop = page.getCropBox();
			this.cropLeft = crop.getLowerLeftX();
			this.cropTop = crop.getUpperRightY();
			this.pageArea = crop.getWidth() * crop.getHeight();
			resetPath();
		}

		private void resetPath() {
			minX = minY = Float.MAX_VALUE;
			maxX = maxY = -Float.MAX_VALUE;
			hasPath = false;
			rectangles.clear();
		}

		private void addPoint(double x, double y) {
			minX = (float) Math.min(minX, x);
			minY = (float) Math.min(minY, y);
			maxX = (float) Math.max(maxX, x);
			maxY = (float) Math.max(maxY, y);
			hasPath = true;
		}

		/** PDF 좌표(왼쪽 아래 원점) → 페이지 좌표(왼쪽 위 원점) */
		private Box toBox(float left, float lowY, float right, float highY) {
			return new Box(left - cropLeft, cropTop - highY, right - cropLeft, cropTop - lowY);
		}

		/** 네 변이 모두 가로 또는 세로인 사각형인지 */
		private static boolean isAxisAligned(Point2D[] corners) {
			for (int i = 0; i < 4; i++) {
				Point2D a = corners[i];
				Point2D b = corners[(i + 1) % 4];
				if (Math.abs(a.getX() - b.getX()) > 0.05 && Math.abs(a.getY() - b.getY()) > 0.05) return false;
			}
			return true;
		}

		/** 그린 경로 하나를 그래픽으로 기록. 선으로 그린(stroke) 경로만 사각형 테두리를 남긴다. */
		private void recordPath(boolean stroked) {
			if (!hasPath) return;
			Box box = toBox(minX, minY, maxX, maxY);
			List<Box> borders = stroked ? List.copyOf(rectangles) : List.of();
			resetPath();
			if (box.area() >= pageArea * BACKGROUND_RATIO) return;

			GraphicKind kind = (box.width() < LINE_THICKNESS || box.height() < LINE_THICKNESS)
				? GraphicKind.LINE : GraphicKind.SHAPE;
			graphics.add(new Graphic(pageNumber, kind, box, borders));
		}

		@Override
		public void appendRectangle(Point2D p0, Point2D p1, Point2D p2, Point2D p3) {
			addPoint(p0.getX(), p0.getY());
			addPoint(p1.getX(), p1.getY());
			addPoint(p2.getX(), p2.getY());
			addPoint(p3.getX(), p3.getY());
			// 실제 사각형 연산(re)만 기록한다. 경계 상자에서 테두리를 추측하지 않는다.
			Point2D[] corners = {p0, p1, p2, p3};
			if (isAxisAligned(corners)) {
				float left = Float.MAX_VALUE, right = -Float.MAX_VALUE, low = Float.MAX_VALUE, high = -Float.MAX_VALUE;
				for (Point2D point : corners) {
					left = Math.min(left, (float) point.getX());
					right = Math.max(right, (float) point.getX());
					low = Math.min(low, (float) point.getY());
					high = Math.max(high, (float) point.getY());
				}
				if (right > left && high > low) rectangles.add(toBox(left, low, right, high));
			}
		}

		@Override
		public void drawImage(PDImage pdImage) {
			Matrix ctm = getGraphicsState().getCurrentTransformationMatrix();
			// 이미지는 단위 사각형을 CTM으로 변환한 영역에 그려진다
			float[][] corners = {{0, 0}, {1, 0}, {0, 1}, {1, 1}};
			float l = Float.MAX_VALUE, b = Float.MAX_VALUE, r = -Float.MAX_VALUE, t = -Float.MAX_VALUE;
			for (float[] c : corners) {
				Point2D.Float p = ctm.transformPoint(c[0], c[1]);
				l = Math.min(l, p.x);
				r = Math.max(r, p.x);
				b = Math.min(b, p.y);
				t = Math.max(t, p.y);
			}
			// 클리핑 경로 밖은 보이지 않으므로 보이는 부분만 남긴다
			Rectangle2D visible = getGraphicsState().getCurrentClippingPath().getBounds2D();
			l = Math.max(l, (float) visible.getMinX());
			r = Math.min(r, (float) visible.getMaxX());
			b = Math.max(b, (float) visible.getMinY());
			t = Math.min(t, (float) visible.getMaxY());
			if (r <= l || t <= b) return;
			// 아주 얇은 이미지는 선 (표 괘선을 1픽셀 이미지로 그리는 PDF가 있음)
			GraphicKind kind = (r - l < LINE_THICKNESS || t - b < LINE_THICKNESS) ? GraphicKind.LINE : GraphicKind.IMAGE;
			graphics.add(new Graphic(pageNumber, kind, toBox(l, b, r, t)));
		}

		@Override
		public void clip(int windingRule) {
			// 클리핑 경로는 그려지지 않으므로 그래픽으로 기록하지 않고 (이어지는 endPath에서 버림)
			// 이미지의 보이는 영역 계산에만 쓴다. 저장/복원(q/Q)은 그래픽 상태가 처리한다.
			if (!hasPath) return;
			getGraphicsState().intersectClippingPath(
				new Area(new Rectangle2D.Float(minX, minY, maxX - minX, maxY - minY)));
		}

		@Override
		public void moveTo(float x, float y) {
			addPoint(x, y);
			current.setLocation(x, y);
		}

		@Override
		public void lineTo(float x, float y) {
			addPoint(x, y);
			current.setLocation(x, y);
		}

		@Override
		public void curveTo(float x1, float y1, float x2, float y2, float x3, float y3) {
			addPoint(x1, y1);
			addPoint(x2, y2);
			addPoint(x3, y3);
			current.setLocation(x3, y3);
		}

		@Override
		public Point2D getCurrentPoint() {
			return current;
		}

		@Override
		public void closePath() {
		}

		@Override
		public void endPath() {
			resetPath();
		}

		@Override
		public void strokePath() {
			recordPath(true);
		}

		@Override
		public void fillPath(int windingRule) {
			recordPath(false);
		}

		@Override
		public void fillAndStrokePath(int windingRule) {
			recordPath(true);
		}

		@Override
		public void shadingFill(COSName shadingName) {
		}
	}
}
