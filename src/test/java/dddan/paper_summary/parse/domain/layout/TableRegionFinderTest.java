package dddan.paper_summary.parse.domain.layout;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;

/**
 * 캡션 기준 표 영역 찾기 (좌표는 페이지 왼쪽 위 원점, PADDING 3pt 포함)
 * 본문 줄은 72~540 너비로 3줄 이상 두어 본문 줄 너비(468)를 정한다.
 */
class TableRegionFinderTest {

	private final List<TextLine> lines = new ArrayList<>();
	private final List<Caption> captions = new ArrayList<>();
	private final List<Graphic> graphics = new ArrayList<>();

	private void line(float x0, float top, float x1) {
		lines.add(new TextLine(1, "text", new Box(x0, top, x1, top + 6)));
	}

	private void bodyLines(float top, int count) {
		for (int i = 0; i < count; i++) line(72, top + i * 10, 540);
	}

	private void rule(float x0, float y, float x1) {
		graphics.add(new Graphic(1, GraphicKind.LINE, new Box(x0, y, x1, y)));
	}

	private Caption caption(float top, String label) {
		Box box = new Box(72, top, 540, top + 6);
		lines.add(new TextLine(1, "Table " + label + ": caption", box));
		Caption c = new Caption(1, CaptionKind.TABLE, label, box);
		captions.add(c);
		return c;
	}

	private PageLayout page() {
		return new PageLayout(1, 612, 792, lines, captions, graphics);
	}

	@Test
	@DisplayName("캡션이 표 아래: 캡션 위 가로선부터 가로선을 이어 붙이고, 위 본문 줄에서 멈춘다")
	void tableAboveCaption() {
		rule(100, 60, 500);                 // 다른 표의 가로선
		bodyLines(70, 3);                   // 본문 (70~96)
		rule(100, 110, 500);                // 위 가로선
		line(110, 115, 200);
		rule(100, 125, 500);                // 머리글 아래 가로선
		line(110, 130, 200);
		line(300, 140, 400);
		rule(100, 150, 500);                // 아래 가로선
		Caption cap = caption(160, "1");

		Box region = TableRegionFinder.find(page(), cap, TableRegionFinder.Side.ABOVE).orElseThrow();
		assertEquals(107, region.top(), 0.5);
		assertEquals(153, region.bottom(), 0.5);
		assertEquals(97, region.x0(), 0.5);
		assertEquals(503, region.x1(), 0.5);
	}

	@Test
	@DisplayName("캡션이 표 위: 캡션 아래쪽에서 찾고, 캡션 다음 줄로 표 머리글을 캡션에 붙이지 않는다")
	void tableBelowCaption() {
		Caption cap = caption(60, "2");
		line(72, 70, 300);                  // 캡션 둘째 줄
		rule(100, 80, 500);                 // 위 가로선
		line(110, 84, 200);                 // 머리글 (캡션 줄 간격과 비슷하게 붙어 있음)
		rule(100, 92, 500);
		line(110, 96, 200);
		rule(100, 104, 500);                // 아래 가로선
		bodyLines(120, 3);

		Box region = TableRegionFinder.find(page(), cap, TableRegionFinder.Side.BELOW).orElseThrow();
		assertEquals(77, region.top(), 0.5);
		assertEquals(107, region.bottom(), 0.5);
	}

	@Test
	@DisplayName("위 괘선 없이 머리글만 있는 표는 맨 끝 가로선에 붙은 머리글 줄까지 넣는다")
	void includesHeaderWithoutTopRule() {
		bodyLines(60, 3);                   // 본문 (60~86)
		line(110, 100, 200);                // 머리글 (가로선과 4pt)
		rule(100, 110, 500);
		line(110, 115, 200);
		rule(100, 130, 500);
		Caption cap = caption(140, "3");

		Box region = TableRegionFinder.find(page(), cap, TableRegionFinder.Side.ABOVE).orElseThrow();
		assertEquals(97, region.top(), 0.5);
	}

	@Test
	@DisplayName("표 사이에 낀 캡션은 문서의 주된 쪽(캡션 위 표)을 따른다")
	void sandwichedCaptionFollowsDominantSide() {
		rule(100, 60, 500);                 // 표 1
		line(110, 70, 200);
		rule(100, 90, 500);
		Caption first = caption(100, "1");  // 위 가로선과 10pt
		rule(100, 112, 500);                // 표 2 (캡션과 6pt, 더 가까움)
		line(110, 120, 200);
		rule(100, 140, 500);
		caption(150, "2");
		rule(100, 170, 500);                // 표 3
		line(110, 175, 200);
		rule(100, 190, 500);
		caption(200, "3");

		DocumentLayout layout = new DocumentLayout(List.of(page()), Optional.empty());
		TableRegionFinder.Side side = TableRegionFinder.dominantSide(layout);
		Box region = TableRegionFinder.find(page(), first, side).orElseThrow();

		assertEquals(TableRegionFinder.Side.ABOVE, side);
		assertEquals(57, region.top(), 0.5);
		assertEquals(93, region.bottom(), 0.5);
	}

	@Test
	@DisplayName("캡션 가까이에 가로선이 없으면 영역 없음")
	void emptyWithoutRules() {
		bodyLines(60, 3);
		Caption cap = caption(100, "4");
		bodyLines(120, 3);

		assertTrue(TableRegionFinder.find(page(), cap, TableRegionFinder.Side.ABOVE).isEmpty());
	}
}
