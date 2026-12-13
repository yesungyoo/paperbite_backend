package dddan.paper_summary.parse.domain.layout;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;

/**
 * 캡션 위 그림 영역 찾기 (좌표는 페이지 왼쪽 위 원점, PADDING 3pt 포함)
 */
class FigureRegionFinderTest {

	private final List<TextLine> lines = new ArrayList<>();
	private final List<Caption> captions = new ArrayList<>();
	private final List<Graphic> graphics = new ArrayList<>();

	private void line(float x0, float top, float x1, String text) {
		lines.add(new TextLine(1, text, new Box(x0, top, x1, top + 6)));
	}

	private Caption caption(float x0, float top, float x1, String label) {
		Box box = new Box(x0, top, x1, top + 6);
		lines.add(new TextLine(1, "Figure " + label + ": caption", box));
		Caption c = new Caption(1, CaptionKind.FIGURE, label, box);
		captions.add(c);
		return c;
	}

	private void graphic(GraphicKind kind, float x0, float top, float x1, float bottom) {
		graphics.add(new Graphic(1, kind, new Box(x0, top, x1, bottom)));
	}

	private Optional<Box> find(Caption caption) {
		PageLayout page = new PageLayout(1, 612, 792, lines, captions, graphics);
		return FigureRegionFinder.find(page, caption);
	}

	@Test
	@DisplayName("캡션 바로 위 그래픽과 가까이 붙은 그래픽·짧은 글자를 합치고, 위 본문 줄은 넣지 않는다")
	void joinsNearbyGraphicsAndLabels() {
		line(72, 80, 540, "Body text paragraph that ends right above the figure and spans the column.");
		graphic(GraphicKind.SHAPE, 100, 100, 300, 200);      // 그림 본체
		graphic(GraphicKind.LINE, 305, 150, 400, 150);       // 5pt 옆 화살표
		line(80, 140, 96, "F(x)");                            // 왼쪽 축 이름
		Caption cap = caption(72, 210, 540, "1");

		Box region = find(cap).orElseThrow();
		assertEquals(77, region.x0(), 0.5);        // 축 이름까지
		assertEquals(403, region.x1(), 0.5);       // 화살표까지
		assertEquals(97, region.top(), 0.5);       // 본문 줄(80~86)은 제외
		assertEquals(203, region.bottom(), 0.5);
	}

	@Test
	@DisplayName("캡션 하나 아래 멀리 떨어진 패널도 같은 높이면 함께 넣는다")
	void joinsSidePanels() {
		graphic(GraphicKind.IMAGE, 340, 100, 460, 200);      // 캡션 바로 위
		graphic(GraphicKind.IMAGE, 150, 120, 230, 160);      // 왼쪽 패널, 캡션과 50pt 떨어짐
		Caption cap = caption(100, 205, 500, "2");

		Box region = find(cap).orElseThrow();
		assertEquals(147, region.x0(), 0.5);
		assertEquals(463, region.x1(), 0.5);
	}

	@Test
	@DisplayName("위에 있는 다른 캡션 문단(여러 줄)을 넘지 않는다")
	void stopsAtCaptionAbove() {
		graphic(GraphicKind.SHAPE, 100, 50, 300, 150);       // 위 그림
		caption(72, 155, 540, "1");
		line(72, 166, 300, "second line of the caption above");     // 위 캡션 둘째 줄
		graphic(GraphicKind.SHAPE, 100, 178, 300, 300);      // 아래 그림 (둘째 줄과 6pt)
		Caption cap = caption(72, 305, 540, "2");

		Box region = find(cap).orElseThrow();
		assertEquals(175, region.top(), 0.5);      // 아래 그림만 (178 - 3)
	}

	@Test
	@DisplayName("글 상자 그림: 아래 가로선에서 위 가로선까지 넓힌다")
	void extendsTextBoxToRuleAbove() {
		graphic(GraphicKind.LINE, 72, 100, 540, 100);        // 위 가로선
		line(120, 110, 500, "Context -> a long example passage of the dataset");
		line(180, 120, 400, "Q: question?");
		graphic(GraphicKind.LINE, 72, 140, 540, 140);        // 가운데 가로선
		line(78, 145, 300, "Correct Answer -> yes");
		graphic(GraphicKind.LINE, 72, 160, 540, 160);        // 아래 가로선
		Caption cap = caption(72, 170, 540, "G.1");

		Box region = find(cap).orElseThrow();
		assertEquals(97, region.top(), 0.5);
		assertEquals(163, region.bottom(), 0.5);
	}

	@Test
	@DisplayName("글 상자 그림 위쪽 넓히기는 본문 줄(가로선 양 끝까지 닿는 줄)에서 멈춘다")
	void textBoxStopsAtBodyLine() {
		graphic(GraphicKind.LINE, 72, 60, 540, 60);          // 더 위의 가로선 (다른 표 등)
		line(72, 80, 540, "Body paragraph line spanning the full text width of the page.");
		graphic(GraphicKind.LINE, 72, 100, 540, 100);
		line(120, 110, 500, "Context -> example");
		graphic(GraphicKind.LINE, 72, 140, 540, 140);
		Caption cap = caption(72, 150, 540, "G.2");

		Box region = find(cap).orElseThrow();
		assertEquals(97, region.top(), 0.5);
	}

	@Test
	@DisplayName("캡션 위에 그래픽이 없으면 영역 없음")
	void emptyWithoutGraphics() {
		line(72, 100, 540, "Only text above this caption.");
		Caption cap = caption(72, 110, 540, "3");

		assertTrue(find(cap).isEmpty());
	}

	@Test
	@DisplayName("캡션 위에 그래픽이 없으면 캡션 아래에서 찾는다 (캡션이 그림 위에 있는 형식)")
	void findsBelowWhenCaptionIsAbove() {
		Caption cap = caption(72, 100, 540, "4");
		graphic(GraphicKind.SHAPE, 100, 115, 300, 200);      // 캡션 아래 9pt

		Box region = find(cap).orElseThrow();
		assertEquals(112, region.top(), 0.5);
		assertEquals(203, region.bottom(), 0.5);
	}
}
