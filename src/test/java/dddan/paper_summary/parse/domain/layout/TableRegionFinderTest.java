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

	@Test
	void fallbackRecoversAboveCaption() {
		rule(100, 100, 500);
		line(110, 112, 200);
		rule(100, 130, 500);
		Caption cap = caption(180, "1");
		Box region = TableRegionFinder.find(page(), cap, TableRegionFinder.Side.ABOVE).orElseThrow();
		assertEquals(97, region.top(), 0.5);
		assertEquals(133, region.bottom(), 0.5);
	}

	@Test
	void fallbackRecoversBelowCaption() {
		Caption cap = caption(60, "1");
		rule(100, 110, 500);
		line(110, 120, 200);
		rule(100, 140, 500);
		Box region = TableRegionFinder.find(page(), cap, TableRegionFinder.Side.BELOW).orElseThrow();
		assertEquals(107, region.top(), 0.5);
		assertEquals(143, region.bottom(), 0.5);
	}

	@Test
	void fallbackRejectsBodyBetween() {
		rule(100, 100, 500);
		line(110, 112, 200);
		rule(100, 130, 500);
		bodyLines(140, 3);
		Caption cap = caption(180, "1");
		assertTrue(TableRegionFinder.find(page(), cap, TableRegionFinder.Side.ABOVE).isEmpty());
	}

	@Test
	void fallbackRejectsSingleRule() {
		rule(100, 130, 500);
		Caption cap = caption(180, "1");
		assertTrue(TableRegionFinder.find(page(), cap, TableRegionFinder.Side.ABOVE).isEmpty());
	}

	@Test
	void fallbackRejectsBeyondLimit() {
		rule(100, 70, 500);
		line(110, 80, 200);
		rule(100, 90, 500);
		Caption cap = caption(180, "1");
		assertTrue(TableRegionFinder.find(page(), cap, TableRegionFinder.Side.ABOVE).isEmpty());
	}

	@Test
	void strictOppositeSideWinsBeforeFallback() {
		rule(100, 100, 500);
		line(110, 112, 200);
		rule(100, 130, 500);
		Caption cap = caption(180, "1");
		rule(100, 195, 500);
		line(110, 205, 200);
		rule(100, 220, 500);
		Box region = TableRegionFinder.find(page(), cap, TableRegionFinder.Side.ABOVE).orElseThrow();
		assertEquals(192, region.top(), 0.5);
	}

	@Test
	void expandsAlignedRowsTowardCaption() {
		rule(100, 100, 500); line(110, 110, 190); line(300, 110, 340); rule(100, 125, 500);
		line(110, 132, 185); line(300, 132, 340);
		line(110, 142, 180); line(302, 142, 340);
		Caption cap = caption(170, "1");
		Box region = TableRegionFinder.find(page(), cap, TableRegionFinder.Side.ABOVE).orElseThrow();
		assertEquals(151, region.bottom(), 0.5);
	}

	@Test
	void expandsFlippedRowsTowardCaption() {
		Caption cap = caption(60, "1");
		line(110, 76, 185); line(300, 76, 340);
		rule(100, 90, 500); line(110, 98, 190); line(300, 98, 340); rule(100, 112, 500);
		Box region = TableRegionFinder.find(page(), cap, TableRegionFinder.Side.BELOW).orElseThrow();
		assertEquals(73, region.top(), 0.5);
	}

	@Test
	void expansionStopsAtBody() {
		rule(100, 100, 500); line(110, 110, 190); line(300, 110, 340); rule(100, 125, 500);
		bodyLines(132, 1); line(110, 142, 185); line(300, 142, 340);
		Caption cap = caption(170, "1");
		Box region = TableRegionFinder.find(page(), cap, TableRegionFinder.Side.ABOVE).orElseThrow();
		assertEquals(128, region.bottom(), 0.5);
	}

	@Test
	void expansionBridgesGroupHeadingOnlyWithData() {
		rule(100, 100, 500); line(110, 110, 190); line(300, 110, 340); rule(100, 125, 500);
		line(110, 132, 195); line(110, 142, 185); line(300, 142, 340);
		Caption cap = caption(170, "1");
		Box region = TableRegionFinder.find(page(), cap, TableRegionFinder.Side.ABOVE).orElseThrow();
		assertEquals(151, region.bottom(), 0.5);
	}

	@Test
	void expansionRejectsUnconfirmedHeading() {
		rule(100, 100, 500); line(110, 110, 190); line(300, 110, 340); rule(100, 125, 500);
		line(110, 132, 195);
		Caption cap = caption(170, "1");
		Box region = TableRegionFinder.find(page(), cap, TableRegionFinder.Side.ABOVE).orElseThrow();
		assertEquals(128, region.bottom(), 0.5);
	}

	@Test
	void expandsFallbackRegion() {
		rule(100, 100, 500); line(110, 110, 190); line(300, 110, 340); rule(100, 125, 500);
		line(110, 132, 185); line(300, 132, 340);
		Caption cap = caption(180, "1");
		Box region = TableRegionFinder.find(page(), cap, TableRegionFinder.Side.ABOVE).orElseThrow();
		assertEquals(141, region.bottom(), 0.5);
	}

	@Test
	void expansionRejectsMisalignedCells() {
		rule(100, 100, 500); line(110, 110, 190); line(300, 110, 340); rule(100, 125, 500);
		line(150, 132, 230); line(380, 132, 450);
		Caption cap = caption(170, "1");
		Box region = TableRegionFinder.find(page(), cap, TableRegionFinder.Side.ABOVE).orElseThrow();
		assertEquals(128, region.bottom(), 0.5);
	}

	private Caption narrowCaption(float x0, float y, float x1, String label) {
		Box b = new Box(x0, y, x1, y + 6);
		Caption c = new Caption(1, CaptionKind.TABLE, label, b);
		captions.add(c); lines.add(new TextLine(1, "Table " + label, b));
		return c;
	}

	@Test
	void lateralFencePreventsTextBridgeBelow() {
		Caption left = narrowCaption(110, 70, 315, "1");
		Caption right = narrowCaption(342, 92, 500, "2");
		for (float y : new float[]{83, 110, 160, 190, 260}) rule(108, y, 344);
		for (float y : new float[]{142, 168, 211, 241}) rule(343, y, 504);
		line(110, 120, 200); line(300, 120, 337);
		line(342, 100, 500); line(350, 180, 490);
		Box a = TableRegionFinder.find(page(), left, TableRegionFinder.Side.BELOW).orElseThrow();
		Box b = TableRegionFinder.find(page(), right, TableRegionFinder.Side.BELOW).orElseThrow();
		assertEquals(344, a.x1(), 0.5);
		assertEquals(343, b.x0(), 0.5);
	}

	@Test
	void lateralFencePreventsTextBridgeAbove() {
		rule(100, 100, 300); rule(100, 150, 300);
		rule(299, 110, 500); rule(299, 140, 500);
		line(110, 120, 190); line(299, 125, 490);
		Caption left = narrowCaption(110, 160, 275, "1");
		narrowCaption(315, 160, 490, "2");
		Box a = TableRegionFinder.find(page(), left, TableRegionFinder.Side.ABOVE).orElseThrow();
		assertEquals(300, a.x1(), 0.5);
	}

	@Test
	void noFenceWithoutRivalCaption() {
		rule(100, 100, 300); rule(100, 150, 300);
		rule(299, 110, 500); rule(299, 140, 500);
		line(110, 120, 190); line(299, 125, 490);
		Caption left = narrowCaption(110, 160, 275, "1");
		Box a = TableRegionFinder.find(page(), left, TableRegionFinder.Side.ABOVE).orElseThrow();
		assertEquals(493, a.x1(), 0.5);
	}

	@Test
	void reverseSearchDoesNotStealNextTablesRule() {
		Caption first = caption(150, "1");
		rule(100, 170, 500);
		line(110, 177, 190); line(300, 177, 340);
		line(110, 187, 190); line(300, 187, 340);
		Caption second = caption(198, "2");
		assertTrue(TableRegionFinder.find(page(), first, TableRegionFinder.Side.ABOVE).isEmpty());
		Box region = TableRegionFinder.find(page(), second, TableRegionFinder.Side.ABOVE).orElseThrow();
		assertEquals(196, region.bottom(), 0.5);
	}

	@Test
	void singleRuleFallbackRecoversAlignedRows() {
		rule(100, 100, 500);
		line(110, 107, 190); line(300, 107, 340);
		line(110, 117, 190); line(300, 117, 340);
		line(110, 127, 190); line(300, 127, 340);
		Caption cap = caption(148, "1");
		Box region = TableRegionFinder.find(page(), cap, TableRegionFinder.Side.ABOVE).orElseThrow();
		assertEquals(136, region.bottom(), 0.5);
	}

	@Test
	void singleRuleFallbackRejectsUnalignedRows() {
		rule(100, 100, 500);
		line(110, 107, 190); line(300, 107, 340);
		line(200, 117, 240); line(400, 117, 450);
		Caption cap = caption(148, "1");
		assertTrue(TableRegionFinder.find(page(), cap, TableRegionFinder.Side.ABOVE).isEmpty());
	}

    private void repeatedGroups(boolean metadata, boolean aligned) {
        for (int i = 0; i < 3; i++) {
            int y = 100 + i * 40;
            Box b = new Box(100, y, 300, y + 30);
            graphics.add(new Graphic(1, GraphicKind.SHAPE, b, metadata ? List.of(b) : List.of()));
            for (int j = 0; j < 2; j++) {
                int offset = aligned ? 0 : (i * 2 + j) * 10;
                line(110 + offset, y + 4 + j * 11, 130 + offset);
                line(220 + offset, y + 4 + j * 11, 240 + offset);
            }
        }
    }
    @Test void repeatedStrokedRectanglesRecoverTerminalRows() {
        repeatedGroups(true, true);
        line(110, 90, 130); line(220, 90, 240);
        line(110, 213, 130); line(220, 213, 240);
        line(110, 224, 130);
        Caption cap = caption(245, "1");
        Box region = TableRegionFinder.find(page(), cap, TableRegionFinder.Side.ABOVE).orElseThrow();
        assertEquals(87, region.top(), 0.5);
        assertEquals(233, region.bottom(), 0.5);
    }
    @Test void arbitraryShapeBoundingBoxesAreNotRectangles() {
        repeatedGroups(false, true);
        assertTrue(TableRegionFinder.find(page(), caption(245, "1"), TableRegionFinder.Side.ABOVE).isEmpty());
    }
    @Test void repeatedRectanglesWithoutAlignedRowsAreRejected() {
        repeatedGroups(true, false);
        assertTrue(TableRegionFinder.find(page(), caption(245, "1"), TableRegionFinder.Side.ABOVE).isEmpty());
    }
    @Test void existingRuleSearchTakesPriority() {
        repeatedGroups(true, true);
        rule(100, 235, 300);
        Caption cap = caption(245, "1");
        Box region = TableRegionFinder.find(page(), cap, TableRegionFinder.Side.ABOVE).orElseThrow();
        assertTrue(region.top() > 210);
    }

    private Caption compositeFixture(boolean unrelatedText) {
        for (int i = 0; i < 2; i++) {
            float x = 70 + i * 230;
            rule(x + 2, 110, x + 195); rule(x + 2, 135, x + 195);
            for (int y : new int[]{100, 120, 145}) {
                line(x + 5, y, x + 45); line(x + 85, y, x + 105);
            }
            lines.add(new TextLine(1, "(" + (char)('a' + i) + ") Description", new Box(x, 160, x + 195, 166)));
            lines.add(new TextLine(1, "continued description", new Box(x, 169, x + 195, 175)));
        }
        if (unrelatedText) line(70, 153, 495);
        return caption(185, "2");
    }
    @Test void compositeRegionsPreserveDistinctPanels() {
        Caption cap = compositeFixture(false);
        var result = TableRegionFinder.findComposite(page(), cap).orElseThrow();
        assertEquals(2, result.subTables().size());
        assertTrue(result.region().contains(result.subTables().get(0).descriptionRegion()));
        assertTrue(!result.subTables().get(0).dataRegion().intersects(result.subTables().get(1).dataRegion()));
    }
    @Test void compositeRejectsUnrelatedText() {
        Caption cap = compositeFixture(true);
        assertTrue(TableRegionFinder.findComposite(page(), cap).isEmpty());
    }
    @Test void compositeRejectsMissingLabels() {
        Caption cap = compositeFixture(false);
        lines.removeIf(t -> t.text().startsWith("(b)"));
        assertTrue(TableRegionFinder.findComposite(page(), cap).isEmpty());
    }
}
