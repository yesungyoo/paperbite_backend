package dddan.paper_summary.parse.domain.layout;

import org.junit.jupiter.api.Test;
import java.util.ArrayList;
import java.util.List;
import static org.junit.jupiter.api.Assertions.*;

class OpenGridRecoveryTest {
	private final Caption caption = new Caption(1, CaptionKind.TABLE, "1", new Box(100, 192, 500, 198));
	private final List<TextLine> lines = new ArrayList<>();
	private final List<Graphic> graphics = new ArrayList<>();
	private final List<Caption> captions = new ArrayList<>(List.of(caption));
	private void text(float x0, float x1, float top, float bottom) { lines.add(new TextLine(1, "cell", new Box(x0, top, x1, bottom))); }
	private void vertical(float x, float top, float bottom) { graphics.add(new Graphic(1, GraphicKind.LINE, new Box(x, top, x, bottom))); }
	private void fixture(int dividers) {
		graphics.add(new Graphic(1, GraphicKind.LINE, new Box(150, 112, 450, 112)));
		text(160, 200, 101, 109); text(260, 300, 101, 109); text(380, 420, 101, 109);
		for (int y = 114; y <= 174; y += 12) text(160, 420, y, y + 8);  // 병합된 셀 줄
		for (int i = 0; i < dividers; i++) {
			float x = 240 + i * 100;
			vertical(x, 100, 112);
			for (int y = 112; y <= 172; y += 12) vertical(x, y, y + 12);
		}
	}
	private CaptionScene scene() { return CaptionScene.above(new PageLayout(1, 612, 792, lines, captions, graphics), caption); }
	@Test void recoversOpenGridUsingRepeatedVerticalSegmentsAndMergedRows() {
		fixture(2);
		assertEquals(new Box(147, 97, 453, 187), OpenGridRecovery.find(scene()).orElseThrow());
	}
	@Test void rejectsSingleAxisAndDisconnectedTracks() {
		fixture(1);
		assertTrue(OpenGridRecovery.find(scene()).isEmpty());
		vertical(340, 100, 112); vertical(340, 140, 184);
		assertTrue(OpenGridRecovery.find(scene()).isEmpty());
	}
	@Test void rejectsUnassignedTextBeforeCaption() {
		fixture(2);
		text(160, 420, 188, 191);
		assertTrue(OpenGridRecovery.find(scene()).isEmpty());
	}
	@Test void rejectsMissingHeaderAndOneColumnRows() {
		fixture(2);
		lines.subList(0, 3).clear();
		assertTrue(OpenGridRecovery.find(scene()).isEmpty());
		text(160, 200, 101, 109);
		assertTrue(OpenGridRecovery.find(scene()).isEmpty());
	}
	@Test void rejectsOtherCaptionOrImage() {
		fixture(2);
		captions.add(new Caption(1, CaptionKind.FIGURE, "2", new Box(160, 150, 220, 156)));
		assertTrue(OpenGridRecovery.find(scene()).isEmpty());
		captions.removeLast();
		graphics.add(new Graphic(1, GraphicKind.IMAGE, new Box(160, 150, 220, 160)));
		assertTrue(OpenGridRecovery.find(scene()).isEmpty());
	}
	@Test void finalFallbackIsConnectedToPublicFinder() {
		fixture(2);
		PageLayout page = new PageLayout(1, 612, 792, lines, captions, graphics);
		assertEquals(new Box(147, 97, 453, 187), TableRegionFinder.find(page, caption, TableRegionFinder.Side.ABOVE).orElseThrow());
	}
}
