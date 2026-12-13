package dddan.paper_summary.parse.domain.layout;

import lombok.extern.slf4j.Slf4j;
import java.util.ArrayList;
import java.util.List;

/**
 * 캡션 하나를 기준으로 본 페이지 (영역 찾기 전용)
 * - 항상 "내용이 캡션 위에 있는" 방향으로 맞춰 둔다.
 *   캡션 아래에 내용이 있는 경우는 페이지를 위아래로 뒤집어(below) 같은 로직을 쓴다.
 * - cap: 기준 캡션 (위쪽 탐색은 첫 줄, 아래쪽 탐색은 캡션 문단 전체)
 * - ceiling: 탐색 경계 (다른 캡션을 넘지 않도록)
 * - 찾은 영역은 toPage()로 원래 페이지 좌표로 되돌린다.
 */
@Slf4j
final class CaptionScene {

	/** 캡션 다음 줄로 이어 보는 줄 간격 */
	static final float CAPTION_LINE_GAP = 7f;

	final float width;
	final float height;
	final List<Box> lines;
	final List<Graphic> graphics;
	final List<Box> otherCaptions;
	final Box cap;
	final float ceiling;
	private final boolean flipped;

	private CaptionScene(float width, float height, List<Box> lines, List<Graphic> graphics,
		List<Box> otherCaptions, Box cap, float ceiling, boolean flipped) {
		this.width = width;
		this.height = height;
		this.lines = lines;
		this.graphics = graphics;
		this.otherCaptions = otherCaptions;
		this.cap = cap;
		this.ceiling = ceiling;
		this.flipped = flipped;
	}

	/** 캡션 위쪽을 찾는 장면 */
	static CaptionScene above(PageLayout page, Caption caption) {
		Box cap = caption.box();
		float ceiling = 0;
		List<Box> others = new ArrayList<>();
		for (Caption other : page.captions()) {
			if (other == caption) continue;
			others.add(other.box());
			Box o = other.box();
			if (o.bottom() <= cap.top() && o.horizontalOverlap(cap) > 0) {
				ceiling = Math.max(ceiling, captionBlock(page, o, cap.top()).bottom());
			}
		}
		log.debug("[SCENE] caption={} page={} direction=ABOVE cap={} ceiling={} graphics={} others={}", caption.name(), page.pageNumber(), cap, ceiling, page.graphics().size(), others);
		return new CaptionScene(page.width(), page.height(), lineBoxes(page), page.graphics(),
			others, cap, ceiling, false);
	}

	/** 캡션 아래쪽을 찾는 장면 (페이지를 위아래로 뒤집음) */
	static CaptionScene below(PageLayout page, Caption caption) {
		float h = page.height();
		Box block = captionBlock(page, caption.box(), h);
		float ceiling = 0;
		List<Box> others = new ArrayList<>();
		for (Caption other : page.captions()) {
			if (other == caption) continue;
			Box o = flip(other.box(), h);
			others.add(o);
			if (other.box().top() >= block.bottom() && other.box().horizontalOverlap(block) > 0) {
				ceiling = Math.max(ceiling, o.bottom());
			}
		}
		List<Box> lines = lineBoxes(page).stream().map(b -> flip(b, h)).toList();
		List<Graphic> graphics = page.graphics().stream()
			.map(g -> new Graphic(g.pageNumber(), g.kind(), flip(g.box(), h)))
			.toList();
		log.debug("[SCENE] caption={} page={} direction=BELOW first={} block={} flippedCap={} ceiling={} graphics={} others={}", caption.name(), page.pageNumber(), caption.box(), block, flip(block, h), ceiling, graphics.size(), others);
		return new CaptionScene(page.width(), h, lines, graphics, others, flip(block, h), ceiling, true);
	}

	String direction() { return flipped ? "BELOW" : "ABOVE"; }

	/** 찾은 영역을 원래 페이지 좌표로 */
	Box toPage(Box b) {
		return flipped ? flip(b, height) : b;
	}

	/**
	 * 캡션이 놓인 단의 가로 범위
	 * - 캡션이 페이지 가운데를 가로지르면 페이지 전체, 아니면 왼쪽 또는 오른쪽 절반
	 */
	float[] column() {
		float mid = width / 2;
		if (cap.x1() <= mid) return new float[] {0, mid};
		if (cap.x0() >= mid) return new float[] {mid, width};
		return new float[] {0, width};
	}

	/** 캡션 첫 줄에서 이어지는 줄들까지 포함한 캡션 문단 (limit 위까지만, 그래픽을 만나면 멈춤) */
	static Box captionBlock(PageLayout page, Box first, float limit) {
		Box block = first;
		boolean extended = true;
		while (extended) {
			extended = false;
			for (TextLine t : page.lines()) {
				Box b = t.box();
				if (b.top() > block.bottom() && b.top() - block.bottom() <= CAPTION_LINE_GAP && b.bottom() <= limit
					&& b.horizontalOverlap(first) > 0 && !graphicBetween(page, block, b)) {
					log.debug("[SCENE-EXTEND] page={} first={} previous={} line={}", page.pageNumber(), first, block, b);
					block = block.union(b);
					extended = true;
				}
			}
		}
		return block;
	}

	/** 캡션 줄과 다음 줄 사이에 그래픽(표 괘선 등)이 있으면 캡션이 끝난 것 */
	private static boolean graphicBetween(PageLayout page, Box block, Box next) {
		for (Graphic g : page.graphics()) {
			Box b = g.box();
			if (b.top() >= block.bottom() - 0.5f && b.bottom() <= next.top() + 0.5f && b.horizontalOverlap(block) > 0) return true;
		}
		return false;
	}

	private static List<Box> lineBoxes(PageLayout page) {
		return page.lines().stream().map(TextLine::box).toList();
	}

	private static Box flip(Box b, float h) {
		return new Box(b.x0(), h - b.bottom(), b.x1(), h - b.top());
	}
}
