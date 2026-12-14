package dddan.paper_summary.parse.domain.layout;

import org.junit.jupiter.api.Test;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import static org.junit.jupiter.api.Assertions.*;

class TrailingRowRecoveryTest {
	private final Box base = new Box(47, 67, 293, 144);
	private final Caption caption = new Caption(1, CaptionKind.TABLE, "1", new Box(50, 154, 290, 160));
	private final List<TextLine> lines = new ArrayList<>();
	private final List<Graphic> graphics = new ArrayList<>();
	private final List<Caption> captions = new ArrayList<>(List.of(caption));

	private void text(float x0, float y0, float x1, float y1) {
		lines.add(new TextLine(1, "row", new Box(x0, y0, x1, y1)));
	}
	private void vertical(float x, float y0, float y1) {
		graphics.add(new Graphic(1, GraphicKind.LINE, new Box(x, y0, x, y1)));
	}
	private void fixture(int dividers) {
		text(53, 132, 281, 139);  // PDF에서 여러 셀이 한 줄로 합쳐진 경우
		text(53, 141, 281, 149);
		for (int i = 0; i < dividers; i++) {
			float x = 110 + i * 55;
			vertical(x, 131, 140);
			vertical(x, 141, 150);
		}
	}
	private Box recover(BodyLinePositions body) {
		PageLayout page = new PageLayout(1, 612, 792, lines, captions, graphics);
		return TrailingRowRecovery.extend(CaptionScene.above(page, caption), base, body);
	}
	@Test void recoversMergedClippedRowWithContinuousDividers() {
		fixture(3);
		assertEquals(new Box(47, 67, 293, 153), recover(BodyLinePositions.UNKNOWN));
	}
	@Test void recoveryIsConnectedToPublicFinder() {
		fixture(3);
		graphics.add(new Graphic(1, GraphicKind.LINE, new Box(50, 70, 290, 70)));
		graphics.add(new Graphic(1, GraphicKind.LINE, new Box(50, 140, 290, 140)));
		PageLayout page = new PageLayout(1, 612, 792, lines, captions, graphics);
		assertEquals(new Box(47, 67, 293, 153), TableRegionFinder.find(page, caption, TableRegionFinder.Side.ABOVE).orElseThrow());
	}
	@Test void doesNotGrowWhenOnlyOneDividerExists() {
		fixture(1);
		assertEquals(base, recover(BodyLinePositions.UNKNOWN));
	}
	@Test void doesNotGrowWhenTextIsNotClipped() {
		fixture(3);
		lines.removeLast();
		assertEquals(base, recover(BodyLinePositions.UNKNOWN));
	}
	@Test void rejectsDisconnectedDividers() {
		text(53, 132, 281, 139);
		text(53, 141, 281, 149);
		for (float x : new float[]{110, 165}) {
			vertical(x, 120, 130);
			vertical(x, 141, 150);
		}
		assertEquals(base, recover(BodyLinePositions.UNKNOWN));
	}
	@Test void rejectsKnownBodyLineEvenWithDividers() {
		fixture(3);
		List<TextLine> bodyLines = new ArrayList<>();
		for (int i = 0; i < 25; i++) bodyLines.add(new TextLine(2, "body", new Box(53, 20 + i * 10, 281, 26 + i * 10)));
		BodyLinePositions body = BodyLinePositions.of(new DocumentLayout(List.of(new PageLayout(2, 612, 792, bodyLines, List.of(), List.of())), Optional.empty()));
		assertTrue(body.known());
		assertEquals(base, recover(body));
	}
	@Test void rejectsOtherCaptionOrImage() {
		fixture(3);
		captions.add(new Caption(1, CaptionKind.FIGURE, "2", new Box(60, 145, 90, 152)));
		assertEquals(base, recover(BodyLinePositions.UNKNOWN));
		captions.removeLast();
		graphics.add(new Graphic(1, GraphicKind.IMAGE, new Box(200, 145, 250, 152)));
		assertEquals(base, recover(BodyLinePositions.UNKNOWN));
	}
	@Test void preservesLeftRightBoundsAndCapsPaddingAtNextText() {
		fixture(3);
		text(60, 151, 180, 153);
		assertEquals(new Box(47, 67, 293, 151), recover(BodyLinePositions.UNKNOWN));
	}
	@Test void alsoWorksWithCaptionAboveTable() {
		fixture(3);
		List<TextLine> flippedLines = lines.stream().map(l -> new TextLine(1, l.text(), flip(l.box()))).toList();
		List<Graphic> flippedGraphics = graphics.stream().map(g -> new Graphic(1, g.kind(), flip(g.box()))).toList();
		// 캡션 문단 연장과 별개로 뒤집힌 좌표에서 행 복구를 확인한다.
		Caption flipped = new Caption(1, CaptionKind.TABLE, "1", flip(new Box(50, 165, 290, 171)));
		PageLayout page = new PageLayout(1, 612, 792, flippedLines, List.of(flipped), flippedGraphics);
		assertEquals(flip(new Box(47, 67, 293, 153)), TrailingRowRecovery.extend(CaptionScene.below(page, flipped), flip(base), BodyLinePositions.UNKNOWN));
	}
	private static Box flip(Box b) { return new Box(b.x0(), 792 - b.bottom(), b.x1(), 792 - b.top()); }
}
