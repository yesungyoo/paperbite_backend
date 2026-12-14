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

	// ---------------------------------------------------------------
	// 확장 탐색: 캡션과 가로선 사이가 SEED_GAP(30pt)보다 먼 표
	// ---------------------------------------------------------------

	@Test
	@DisplayName("확장 탐색: 캡션에서 30pt보다 멀리 있는 표도 가로선 두 개와 사이 글자가 있으면 찾는다 (캡션이 표 아래)")
	void fallbackRecoversAboveCaption() {
		rule(100, 100, 500);
		line(110, 112, 200);
		rule(100, 130, 500);
		Caption cap = caption(180, "1");   // 아래 가로선과 50pt

		Box region = TableRegionFinder.find(page(), cap, TableRegionFinder.Side.ABOVE).orElseThrow();

		assertEquals(97, region.top(), 0.5);
		assertEquals(133, region.bottom(), 0.5);
	}

	@Test
	@DisplayName("확장 탐색: 캡션이 표 위에 있는 경우도 같은 규칙으로 찾는다")
	void fallbackRecoversBelowCaption() {
		Caption cap = caption(60, "1");    // 위 가로선과 44pt
		rule(100, 110, 500);
		line(110, 120, 200);
		rule(100, 140, 500);

		Box region = TableRegionFinder.find(page(), cap, TableRegionFinder.Side.BELOW).orElseThrow();

		assertEquals(107, region.top(), 0.5);
		assertEquals(143, region.bottom(), 0.5);
	}

	@Test
	@DisplayName("확장 탐색: 표와 캡션 사이에 본문 줄이 있으면 찾지 않는다")
	void fallbackRejectsBodyBetween() {
		rule(100, 100, 500);
		line(110, 112, 200);
		rule(100, 130, 500);
		bodyLines(140, 3);
		Caption cap = caption(180, "1");

		assertTrue(TableRegionFinder.find(page(), cap, TableRegionFinder.Side.ABOVE).isEmpty());
	}

	@Test
	@DisplayName("확장 탐색: 가로선 하나만으로는 표로 보지 않는다")
	void fallbackRejectsSingleRule() {
		rule(100, 130, 500);
		Caption cap = caption(180, "1");

		assertTrue(TableRegionFinder.find(page(), cap, TableRegionFinder.Side.ABOVE).isEmpty());
	}

	@Test
	@DisplayName("확장 탐색: 캡션에서 80pt보다 먼 가로선은 쓰지 않는다")
	void fallbackRejectsBeyondLimit() {
		rule(100, 70, 500);
		line(110, 80, 200);
		rule(100, 90, 500);                // 캡션과 90pt
		Caption cap = caption(180, "1");

		assertTrue(TableRegionFinder.find(page(), cap, TableRegionFinder.Side.ABOVE).isEmpty());
	}

	@Test
	@DisplayName("반대쪽 30pt 안에 표가 있으면 확장 탐색보다 그쪽을 먼저 쓴다")
	void strictOppositeSideWinsBeforeFallback() {
		rule(100, 100, 500);               // 위쪽 표 (캡션과 50pt)
		line(110, 112, 200);
		rule(100, 130, 500);
		Caption cap = caption(180, "1");
		rule(100, 195, 500);               // 아래쪽 표 (캡션과 9pt)
		line(110, 205, 200);
		rule(100, 220, 500);

		Box region = TableRegionFinder.find(page(), cap, TableRegionFinder.Side.ABOVE).orElseThrow();

		assertEquals(192, region.top(), 0.5);
	}

	// ---------------------------------------------------------------
	// 캡션 쪽으로 행 늘리기: 마지막 가로선 뒤에 이어지는 데이터 행
	// ---------------------------------------------------------------

	/** 머리글 행 (두 칸) */
	private void headerRow(float top) {
		line(110, top, 190);
		line(300, top, 340);
	}

	@Test
	@DisplayName("마지막 가로선 뒤에도 칸이 맞는 행이 이어지면 캡션 쪽으로 영역을 늘린다")
	void expandsAlignedRowsTowardCaption() {
		rule(100, 100, 500);
		headerRow(110);
		rule(100, 125, 500);
		line(110, 132, 185);
		line(300, 132, 340);
		line(110, 142, 180);
		line(302, 142, 340);
		Caption cap = caption(170, "1");

		Box region = TableRegionFinder.find(page(), cap, TableRegionFinder.Side.ABOVE).orElseThrow();

		assertEquals(151, region.bottom(), 0.5);
	}

	@Test
	@DisplayName("캡션이 표 위에 있을 때도 같은 방식으로 캡션 쪽 행을 넣는다")
	void expandsFlippedRowsTowardCaption() {
		Caption cap = caption(60, "1");
		line(110, 76, 185);
		line(300, 76, 340);
		rule(100, 90, 500);
		headerRow(98);
		rule(100, 112, 500);

		Box region = TableRegionFinder.find(page(), cap, TableRegionFinder.Side.BELOW).orElseThrow();

		assertEquals(73, region.top(), 0.5);
	}

	@Test
	@DisplayName("행 늘리기는 본문 줄에서 멈춘다")
	void expansionStopsAtBody() {
		rule(100, 100, 500);
		headerRow(110);
		rule(100, 125, 500);
		bodyLines(132, 1);
		line(110, 142, 185);
		line(300, 142, 340);
		Caption cap = caption(170, "1");

		Box region = TableRegionFinder.find(page(), cap, TableRegionFinder.Side.ABOVE).orElseThrow();

		assertEquals(128, region.bottom(), 0.5);
	}

	@Test
	@DisplayName("한 칸짜리 그룹 제목은 다음 데이터 행이 있을 때만 넣는다")
	void expansionBridgesGroupHeadingOnlyWithData() {
		rule(100, 100, 500);
		headerRow(110);
		rule(100, 125, 500);
		line(110, 132, 195);               // 그룹 제목
		line(110, 142, 185);               // 데이터 행
		line(300, 142, 340);
		Caption cap = caption(170, "1");

		Box region = TableRegionFinder.find(page(), cap, TableRegionFinder.Side.ABOVE).orElseThrow();

		assertEquals(151, region.bottom(), 0.5);
	}

	@Test
	@DisplayName("뒤에 데이터 행이 없는 그룹 제목은 넣지 않는다")
	void expansionRejectsUnconfirmedHeading() {
		rule(100, 100, 500);
		headerRow(110);
		rule(100, 125, 500);
		line(110, 132, 195);
		Caption cap = caption(170, "1");

		Box region = TableRegionFinder.find(page(), cap, TableRegionFinder.Side.ABOVE).orElseThrow();

		assertEquals(128, region.bottom(), 0.5);
	}

	@Test
	@DisplayName("확장 탐색으로 찾은 영역도 캡션 쪽 행을 늘린다")
	void expandsFallbackRegion() {
		rule(100, 100, 500);
		headerRow(110);
		rule(100, 125, 500);
		line(110, 132, 185);
		line(300, 132, 340);
		Caption cap = caption(180, "1");

		Box region = TableRegionFinder.find(page(), cap, TableRegionFinder.Side.ABOVE).orElseThrow();

		assertEquals(141, region.bottom(), 0.5);
	}

	@Test
	@DisplayName("칸 위치가 맞지 않는 행은 넣지 않는다")
	void expansionRejectsMisalignedCells() {
		rule(100, 100, 500);
		headerRow(110);
		rule(100, 125, 500);
		line(150, 132, 230);
		line(380, 132, 450);
		Caption cap = caption(170, "1");

		Box region = TableRegionFinder.find(page(), cap, TableRegionFinder.Side.ABOVE).orElseThrow();

		assertEquals(128, region.bottom(), 0.5);
	}

	// ---------------------------------------------------------------
	// 나란히 놓인 두 표
	// ---------------------------------------------------------------

	/** 페이지 너비보다 좁은 표 캡션 */
	private Caption narrowCaption(float x0, float top, float x1, String label) {
		Box box = new Box(x0, top, x1, top + 6);
		Caption c = new Caption(1, CaptionKind.TABLE, label, box);
		captions.add(c);
		lines.add(new TextLine(1, "Table " + label, box));
		return c;
	}

	@Test
	@DisplayName("나란한 두 표(캡션이 표 위): 글자 줄이 이어져도 각 표가 옆 표 영역을 넘지 않는다")
	void lateralFencePreventsTextBridgeBelow() {
		Caption left = narrowCaption(110, 70, 315, "1");
		Caption right = narrowCaption(342, 92, 500, "2");
		for (float y : new float[] {83, 110, 160, 190, 260}) rule(108, y, 344);   // 왼쪽 표
		for (float y : new float[] {142, 168, 211, 241}) rule(343, y, 504);       // 오른쪽 표
		line(110, 120, 200);
		line(300, 120, 337);
		line(342, 100, 500);
		line(350, 180, 490);

		Box leftRegion = TableRegionFinder.find(page(), left, TableRegionFinder.Side.BELOW).orElseThrow();
		Box rightRegion = TableRegionFinder.find(page(), right, TableRegionFinder.Side.BELOW).orElseThrow();

		assertEquals(344, leftRegion.x1(), 0.5);
		assertEquals(343, rightRegion.x0(), 0.5);
	}

	@Test
	@DisplayName("나란한 두 표(캡션이 표 아래): 왼쪽 표가 오른쪽 표 글자까지 넓어지지 않는다")
	void lateralFencePreventsTextBridgeAbove() {
		rule(100, 100, 300);
		rule(100, 150, 300);
		rule(299, 110, 500);
		rule(299, 140, 500);
		line(110, 120, 190);
		line(299, 125, 490);
		Caption left = narrowCaption(110, 160, 275, "1");
		narrowCaption(315, 160, 490, "2");

		Box region = TableRegionFinder.find(page(), left, TableRegionFinder.Side.ABOVE).orElseThrow();

		assertEquals(300, region.x1(), 0.5);
	}

	@Test
	@DisplayName("옆에 다른 표 캡션이 없으면 경계를 두지 않는다")
	void noFenceWithoutRivalCaption() {
		rule(100, 100, 300);
		rule(100, 150, 300);
		rule(299, 110, 500);
		rule(299, 140, 500);
		line(110, 120, 190);
		line(299, 125, 490);
		Caption left = narrowCaption(110, 160, 275, "1");

		Box region = TableRegionFinder.find(page(), left, TableRegionFinder.Side.ABOVE).orElseThrow();

		assertEquals(493, region.x1(), 0.5);
	}

	@Test
	@DisplayName("반대쪽 탐색이 다음 표의 가로선을 가져가지 않는다")
	void reverseSearchDoesNotStealNextTablesRule() {
		Caption first = caption(150, "1");
		rule(100, 170, 500);
		headerRow(177);
		headerRow(187);
		Caption second = caption(198, "2");

		assertTrue(TableRegionFinder.find(page(), first, TableRegionFinder.Side.ABOVE).isEmpty());
		Box region = TableRegionFinder.find(page(), second, TableRegionFinder.Side.ABOVE).orElseThrow();
		assertEquals(196, region.bottom(), 0.5);
	}

	// ---------------------------------------------------------------
	// 가로선 하나 + 칸이 맞는 행들
	// ---------------------------------------------------------------

	@Test
	@DisplayName("가로선이 하나뿐이어도 그 아래 칸이 맞는 행이 두 줄 이상 이어지면 표로 본다")
	void singleRuleFallbackRecoversAlignedRows() {
		rule(100, 100, 500);
		headerRow(107);
		headerRow(117);
		headerRow(127);
		Caption cap = caption(148, "1");

		Box region = TableRegionFinder.find(page(), cap, TableRegionFinder.Side.ABOVE).orElseThrow();

		assertEquals(136, region.bottom(), 0.5);
	}

	@Test
	@DisplayName("가로선 하나 아래 행들의 칸이 맞지 않으면 표로 보지 않는다")
	void singleRuleFallbackRejectsUnalignedRows() {
		rule(100, 100, 500);
		headerRow(107);
		line(200, 117, 240);
		line(400, 117, 450);
		Caption cap = caption(148, "1");

		assertTrue(TableRegionFinder.find(page(), cap, TableRegionFinder.Side.ABOVE).isEmpty());
	}

	// ---------------------------------------------------------------
	// 테두리 사각형이 반복되는 표 (가로선 대신 칸마다 사각형)
	// ---------------------------------------------------------------

	/**
	 * 30pt 높이 사각형 3개를 40pt 간격으로 두고, 각 사각형 안에 두 칸짜리 행 2개를 넣는다.
	 * @param stroked 실제로 선을 그린 사각형인지 (아니면 도형의 외곽 상자만 있음)
	 * @param aligned 행마다 칸 위치가 같은지
	 */
	private void repeatedGroups(boolean stroked, boolean aligned) {
		for (int i = 0; i < 3; i++) {
			int y = 100 + i * 40;
			Box box = new Box(100, y, 300, y + 30);
			graphics.add(new Graphic(1, GraphicKind.SHAPE, box, stroked ? List.of(box) : List.of()));
			for (int j = 0; j < 2; j++) {
				int offset = aligned ? 0 : (i * 2 + j) * 10;
				line(110 + offset, y + 4 + j * 11, 130 + offset);
				line(220 + offset, y + 4 + j * 11, 240 + offset);
			}
		}
	}

	@Test
	@DisplayName("선으로 그린 사각형이 반복되고 칸이 맞으면 표로 보고, 앞뒤에 붙은 행까지 넣는다")
	void repeatedStrokedRectanglesRecoverTerminalRows() {
		repeatedGroups(true, true);
		line(110, 90, 130);                // 사각형 위 머리글 행
		line(220, 90, 240);
		line(110, 213, 130);               // 사각형 아래 행
		line(220, 213, 240);
		line(110, 224, 130);
		Caption cap = caption(245, "1");

		Box region = TableRegionFinder.find(page(), cap, TableRegionFinder.Side.ABOVE).orElseThrow();

		assertEquals(87, region.top(), 0.5);
		assertEquals(233, region.bottom(), 0.5);
	}

	@Test
	@DisplayName("선이 아닌 도형의 외곽 상자는 사각형 테두리로 보지 않는다")
	void arbitraryShapeBoundingBoxesAreNotRectangles() {
		repeatedGroups(false, true);
		Caption cap = caption(245, "1");

		assertTrue(TableRegionFinder.find(page(), cap, TableRegionFinder.Side.ABOVE).isEmpty());
	}

	@Test
	@DisplayName("사각형이 반복돼도 칸이 맞는 행이 없으면 표로 보지 않는다")
	void repeatedRectanglesWithoutAlignedRowsAreRejected() {
		repeatedGroups(true, false);
		Caption cap = caption(245, "1");

		assertTrue(TableRegionFinder.find(page(), cap, TableRegionFinder.Side.ABOVE).isEmpty());
	}

	@Test
	@DisplayName("캡션 가까이에 가로선이 있으면 사각형 탐색보다 기존 가로선 탐색을 쓴다")
	void existingRuleSearchTakesPriority() {
		repeatedGroups(true, true);
		rule(100, 235, 300);
		Caption cap = caption(245, "1");

		Box region = TableRegionFinder.find(page(), cap, TableRegionFinder.Side.ABOVE).orElseThrow();

		assertTrue(region.top() > 210);
	}

	// ---------------------------------------------------------------
	// 하위표 묶음: (a), (b) 라벨이 붙은 작은 표 여러 개 + 캡션 하나
	// ---------------------------------------------------------------

	/**
	 * 나란한 하위표 두 개(가로선 2개, 행 3개, 아래에 "(a) 설명" 두 줄)와 그 아래 Table 2 캡션
	 * @param unrelatedText 하위표 사이에 어느 하위표에도 속하지 않는 줄을 넣을지
	 */
	private Caption compositeFixture(boolean unrelatedText) {
		for (int i = 0; i < 2; i++) {
			float x = 70 + i * 230;
			rule(x + 2, 110, x + 195);
			rule(x + 2, 135, x + 195);
			for (int y : new int[] {100, 120, 145}) {
				line(x + 5, y, x + 45);
				line(x + 85, y, x + 105);
			}
			lines.add(new TextLine(1, "(" + (char) ('a' + i) + ") Description", new Box(x, 160, x + 195, 166)));
			lines.add(new TextLine(1, "continued description", new Box(x, 169, x + 195, 175)));
		}
		if (unrelatedText) line(70, 153, 495);
		return caption(185, "2");
	}

	@Test
	@DisplayName("하위표 묶음: 하위표마다 데이터 영역과 설명 영역을 따로 나누고, 서로 겹치지 않는다")
	void compositeRegionsPreserveDistinctPanels() {
		Caption cap = compositeFixture(false);

		var result = TableRegionFinder.findComposite(page(), cap).orElseThrow();

		assertEquals(2, result.subTables().size());
		assertTrue(result.region().contains(result.subTables().get(0).descriptionRegion()));
		assertFalse(result.subTables().get(0).dataRegion().intersects(result.subTables().get(1).dataRegion()));
	}

	@Test
	@DisplayName("하위표 묶음: 어느 하위표에도 속하지 않는 글자가 있으면 묶지 않는다")
	void compositeRejectsUnrelatedText() {
		Caption cap = compositeFixture(true);

		assertTrue(TableRegionFinder.findComposite(page(), cap).isEmpty());
	}

	@Test
	@DisplayName("하위표 묶음: 라벨이 (a) 다음 (b)로 이어지지 않으면 묶지 않는다")
	void compositeRejectsMissingLabels() {
		Caption cap = compositeFixture(false);
		lines.removeIf(t -> t.text().startsWith("(b)"));

		assertTrue(TableRegionFinder.findComposite(page(), cap).isEmpty());
	}

	/** 2단 본문 (72~300, 312~540)을 표 아래쪽에 30줄씩 두어 본문 위치를 정한다 */
	private BodyLinePositions twoColumnBody() {
		for (int i = 0; i < 30; i++) {
			line(72, 300 + i * 10, 300);
			line(312, 300 + i * 10, 540);
		}
		return BodyLinePositions.of(new DocumentLayout(List.of(page()), Optional.empty()));
	}

	@Test
	@DisplayName("본문 위치를 알면 본문 단보다 넓게 합쳐진 표 머리글 줄에서 멈추지 않는다")
	void wideMergedHeaderIsNotBody() {
		BodyLinePositions body = twoColumnBody();
		rule(100, 110, 500);                // 위 가로선
		line(110, 115, 490);                // 여러 칸이 한 줄로 합쳐진 머리글 (단 너비 228보다 넓음)
		rule(100, 125, 500);
		line(110, 130, 200);
		rule(100, 145, 500);                // 아래 가로선
		Caption cap = caption(155, "1");

		Box known = TableRegionFinder.find(page(), cap, TableRegionFinder.Side.ABOVE, body).orElseThrow();
		Box unknown = TableRegionFinder.find(page(), cap, TableRegionFinder.Side.ABOVE).orElseThrow();
		assertEquals(107, known.top(), 0.5);
		assertEquals(122, unknown.top(), 0.5);   // 이전 방식: 넓은 줄을 본문으로 보고 멈춤
	}

	@Test
	@DisplayName("본문 위치와 양 끝이 맞는 줄(단 본문, 두 단 전체 폭)에서는 멈춘다")
	void stopsAtLineMatchingBodyPosition() {
		BodyLinePositions body = twoColumnBody();
		rule(60, 80, 550);                  // 다른 표의 가로선
		line(72, 90, 540);                  // 두 단에 걸친 각주
		rule(60, 110, 550);
		line(110, 115, 200);
		rule(60, 125, 550);
		Caption cap = caption(135, "2");

		Box region = TableRegionFinder.find(page(), cap, TableRegionFinder.Side.ABOVE, body).orElseThrow();
		assertEquals(107, region.top(), 0.5);
	}

	@Test
	@DisplayName("표 폭의 절반보다 짧은 선(그림 축 등)으로는 이어 붙이지 않는다")
	void doesNotChainShortRule() {
		rule(100, 80, 180);                 // 위쪽 그림의 축 (80pt)
		rule(100, 110, 500);
		line(110, 115, 200);
		rule(100, 125, 500);
		Caption cap = caption(135, "3");

		Box region = TableRegionFinder.find(page(), cap, TableRegionFinder.Side.ABOVE).orElseThrow();
		assertEquals(107, region.top(), 0.5);
	}
}
