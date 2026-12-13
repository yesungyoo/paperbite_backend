package dddan.paper_summary.parse.domain.layout;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * 표 캡션의 표 영역을 찾는다.
 * - 표는 가로선(괘선)으로 경계를 그린다는 점을 이용한다.
 * - 캡션 위·아래 중 문서에서 표가 주로 놓인 쪽을 먼저 찾고, 없으면 반대쪽을 찾는다.
 *   (캡션이 표 위에 오는 형식과 아래에 오는 형식 모두)
 * - 그 가로선에서 캡션 반대쪽으로 가로선을 차례로 이어 붙인다.
 *   가로선 사이에 본문 줄이 있거나 다른 캡션을 만나면 멈춘다.
 * - 캡션 가까이에 가로선이 없으면 영역을 찾지 못한 것으로 본다. (괘선 없는 표)
 */
public final class TableRegionFinder {

	/** 캡션에서 이 거리 안에 있는 가로선에서 시작 */
	static final float SEED_GAP = 30f;
	/** 가로선으로 볼 최소 길이 */
	static final float MIN_RULE_WIDTH = 20f;
	/** 이어 붙일 가로선이 앞 가로선과 가로로 겹쳐야 하는 비율 (짧은 쪽 기준) */
	static final float RULE_OVERLAP_RATIO = 0.5f;
	/** 본문 줄 너비와 이 차이 안이면 본문 줄로 봄 */
	static final float BODY_WIDTH_TOLERANCE = 4f;
	/** 맨 끝 가로선 바깥에서 이 간격 안에 붙은 줄은 머리글로 봄 */
	static final float HEADER_GAP = 6f;
	/** 잘라낼 때 영역 바깥 여백 */
	static final float PADDING = 3f;

	private TableRegionFinder() {
	}

	/** 캡션 기준으로 표가 놓인 쪽 */
	public enum Side { ABOVE, BELOW }

	/**
	 * 문서에서 표가 주로 놓인 쪽
	 * - 한 논문 안에서는 캡션 위치 형식이 같으므로, 캡션마다 더 가까운 가로선 쪽을 세어 많은 쪽을 고른다.
	 * - 위·아래에 모두 가로선이 있는 캡션(표 사이에 낀 캡션)에서 어느 표의 캡션인지 가리는 데 쓴다.
	 */
	public static Side dominantSide(DocumentLayout layout) {
		int above = 0;
		int below = 0;
		Map<Integer, PageLayout> pages = new HashMap<>();
		for (PageLayout p : layout.pages()) pages.put(p.pageNumber(), p);

		for (Caption c : layout.bodyCaptions()) {
			PageLayout page = pages.get(c.pageNumber());
			if (c.kind() != CaptionKind.TABLE || page == null) continue;
			Float up = seedDistance(CaptionScene.above(page, c));
			Float down = seedDistance(CaptionScene.below(page, c));
			if (up != null && (down == null || up < down)) above++;
			else if (down != null && (up == null || down < up)) below++;
		}
		return below > above ? Side.BELOW : Side.ABOVE;
	}

	/** 표 영역. 문서의 주된 쪽에서 먼저 찾고, 없으면 반대쪽에서 찾는다. */
	public static Optional<Box> find(PageLayout page, Caption caption, Side preferred) {
		CaptionScene first = preferred == Side.ABOVE ? CaptionScene.above(page, caption) : CaptionScene.below(page, caption);
		CaptionScene second = preferred == Side.ABOVE ? CaptionScene.below(page, caption) : CaptionScene.above(page, caption);
		for (CaptionScene scene : List.of(first, second)) {
			Box seed = seedRule(scene);
			if (seed != null) return Optional.of(chain(scene, seed));
		}
		return Optional.empty();
	}

	private static Float seedDistance(CaptionScene scene) {
		Box seed = seedRule(scene);
		return seed == null ? null : scene.cap.top() - seed.bottom();
	}

	/** 캡션 위 SEED_GAP 안에서 캡션과 가장 가까운 가로선 */
	private static Box seedRule(CaptionScene scene) {
		Box seed = null;
		for (Box r : rules(scene)) {
			if (scene.cap.top() - r.bottom() > SEED_GAP || r.horizontalOverlap(scene.cap) <= 0) continue;
			if (seed == null || r.bottom() > seed.bottom()) seed = r;
		}
		return seed;
	}

	/** 시작 가로선에서 위로 가로선을 이어 붙인 영역 */
	private static Box chain(CaptionScene scene, Box seed) {
		List<Box> rules = rules(scene);
		float bodyWidth = bodyLineWidth(scene);
		Box region = seed;
		Box last = seed;

		while (true) {
			Box next = null;
			for (Box r : rules) {
				if (r.bottom() >= last.top() - 1) continue;
				if (r.horizontalOverlap(last) < Math.min(r.width(), last.width()) * RULE_OVERLAP_RATIO) continue;
				if (next == null || r.bottom() > next.bottom()) next = r;
			}
			if (next == null || hasBodyLineBetween(scene, next, last, bodyWidth)) break;
			region = region.union(next);
			last = next;
		}

		// 가로선 사이의 글자가 가로선 밖으로 조금 나온 경우까지 포함
		for (Box b : scene.lines) {
			if (b.top() >= region.top() && b.bottom() <= region.bottom() && b.horizontalOverlap(region) > 0) {
				region = region.union(b);
			}
		}

		// 맨 끝 가로선 바깥에 붙은 머리글 줄 (위 괘선 없이 머리글만 있는 표)
		boolean grown = true;
		while (grown) {
			grown = false;
			for (Box b : scene.lines) {
				if (b.bottom() > region.top() || region.top() - b.bottom() > HEADER_GAP || b.top() < scene.ceiling) continue;
				if (b.x0() < region.x0() - PADDING || b.x1() > region.x1() + PADDING) continue;
				if (b.width() >= bodyWidth - BODY_WIDTH_TOLERANCE) continue;
				region = region.union(b);
				grown = true;
			}
		}

		Box padded = new Box(
			Math.max(0, region.x0() - PADDING),
			Math.max(scene.ceiling, region.top() - PADDING),
			Math.min(scene.width, region.x1() + PADDING),
			Math.min(scene.cap.top(), region.bottom() + PADDING));
		return scene.toPage(padded);
	}

	/** 캡션 위, 탐색 경계 아래의 가로선 (캡션과 같은 단) */
	private static List<Box> rules(CaptionScene scene) {
		float[] column = scene.column();
		List<Box> rules = new ArrayList<>();
		for (Graphic g : scene.graphics) {
			Box b = g.box();
			if (g.kind() != GraphicKind.LINE || b.height() > 2 || b.width() < MIN_RULE_WIDTH) continue;
			if (b.bottom() > scene.cap.top() || b.top() < scene.ceiling) continue;
			float inColumn = Math.max(0, Math.min(b.x1(), column[1]) - Math.max(b.x0(), column[0]));
			if (inColumn < b.width() * 0.5f) continue;
			rules.add(b);
		}
		return rules;
	}

	/** 두 가로선 사이에 본문 줄이 있는지 */
	private static boolean hasBodyLineBetween(CaptionScene scene, Box upper, Box lower, float bodyWidth) {
		for (Box b : scene.lines) {
			if (b.top() >= upper.bottom() && b.bottom() <= lower.top() && b.horizontalOverlap(lower) > 0
				&& b.width() >= bodyWidth - BODY_WIDTH_TOLERANCE) return true;
		}
		return false;
	}

	/**
	 * 캡션이 놓인 단의 본문 줄 너비
	 * - 양쪽 정렬된 본문 줄은 너비가 같으므로, 단 너비의 30% 이상인 줄 중 가장 많은 너비를 본문 줄 너비로 본다.
	 */
	private static float bodyLineWidth(CaptionScene scene) {
		float[] column = scene.column();
		float columnWidth = column[1] - column[0];
		Map<Integer, Integer> counts = new HashMap<>();
		for (Box b : scene.lines) {
			if (b.x0() < column[0] - 1 || b.x1() > column[1] + 1 || b.width() < columnWidth * 0.3f) continue;
			counts.merge(Math.round(b.width()), 1, Integer::sum);
		}
		return counts.entrySet().stream()
			.filter(e -> e.getValue() >= 3)
			.max(Map.Entry.<Integer, Integer>comparingByValue().thenComparing(Map.Entry.comparingByKey()))
			.map(e -> (float) e.getKey())
			.orElse(columnWidth * 0.9f);
	}
}
