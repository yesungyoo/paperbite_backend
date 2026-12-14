package dddan.paper_summary.parse.domain.layout;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * 그림 캡션의 그림 영역을 찾는다.
 * - 먼저 캡션 위를 찾고, 위에 그래픽이 없으면 캡션 아래를 같은 방법으로 찾는다. (캡션이 그림 위에 있는 형식)
 * - 캡션에 붙은 그래픽 객체(선·도형·이미지)에서 시작해, 가까이 붙은 그래픽을 차례로 합친다.
 * - 그래픽 사이의 짧은 글자(축 이름, 범례 등)도 함께 합친다. 본문처럼 긴 줄은 합치지 않는다.
 * - 같은 높이에 나란히 놓인 패널은 거리가 멀어도 합친다. (캡션과 같은 단 안에서, 다른 캡션의 그림이 아닌 것만)
 * - 탐색은 같은 페이지의 다른 캡션을 넘지 않는다. (다른 그림·표를 넘지 않도록)
 * - 다른 그림·표의 것을 가져오지 않는다.
 *   - 다른 캡션에 더 가까운 그래픽·글자는 합치지 않는다. (나란히 놓인 그림)
 *   - 표 영역과 페이지 머리말은 탐색에서 뺀다. (Hints)
 *   - 2단 페이지에서 한쪽 단의 캡션이면 옆 단 본문이 시작하는 곳에서 자른다.
 */
public final class FigureRegionFinder {

	/** 캡션에서 이 거리 안에 있는 그래픽에서 시작 */
	static final float SEED_GAP = 24f;
	/** SEED_GAP 안에 그래픽이 없을 때 시작 그래픽을 찾는 거리 (사이에 본문 줄이 없을 때만) */
	static final float FALLBACK_SEED_GAP = 60f;
	/** 영역과 이 거리 안에 있는 그래픽은 같은 그림으로 합침 */
	static final float JOIN_GAP = 10f;
	/** 영역과 이 거리 안에 있는 글자 줄은 같은 그림으로 합침 (축 이름·범례) */
	static final float LINE_GAP = 6f;
	/** 영역 너비 대비 이 비율 이상인 글자 줄은 본문으로 보고 합치지 않음 */
	static final float BODY_LINE_RATIO = 0.6f;
	/** 글 상자 그림의 위·아래 가로선으로 볼 너비 비율 */
	static final float RULE_WIDTH_RATIO = 0.9f;
	/** 영역 끝에서 이 거리 안에 가로선이 있으면 글 상자 그림으로 봄 */
	static final float RULE_TOP_BAND = 12f;
	/** 가로선 양 끝에서 이 거리 안까지 닿는 줄은 본문 줄로 봄 */
	static final float BODY_LINE_EDGE = 5f;
	/** 이보다 낮은 영역은 그림이 아님 (캡션 밑줄, 수식 가로선 등) */
	static final float MIN_REGION_HEIGHT = 10f;
	/** 2단 페이지로 볼 최소 단별 줄 수 */
	static final int MIN_COLUMN_LINES = 8;
	/** 잘라낼 때 영역 바깥 여백 */
	static final float PADDING = 3f;

	private FigureRegionFinder() {
	}

	/**
	 * 문서 단위로 알아낸 탐색 힌트 (페이지 좌표)
	 * @param contentTop 본문 시작 높이 (머리말 아래). 없으면 0
	 * @param excluded   그림이 아닌 영역 (표 영역)
	 */
	public record Hints(float contentTop, List<Box> excluded) {
		public static final Hints NONE = new Hints(0, List.of());

		public Hints {
			excluded = List.copyOf(excluded);
		}
	}

	public static Optional<Box> find(PageLayout page, Caption caption) {
		return find(page, caption, Hints.NONE);
	}

	public static Optional<Box> find(PageLayout page, Caption caption, Hints hints) {
		boolean twoColumn = isTwoColumn(page);
		Optional<Box> above = find(CaptionScene.above(page, caption), hints, twoColumn);
		if (above.isPresent()) return above;
		return find(CaptionScene.below(page, caption), hints, twoColumn);
	}

	/** 장면 안에서 캡션 위쪽 그림 영역 (원래 페이지 좌표로 반환) */
	private static Optional<Box> find(CaptionScene scene, Hints hints, boolean twoColumn) {
		Box cap = scene.cap;
		// 머리말은 페이지 위쪽에만 있으므로 위쪽 탐색에만 적용
		float ceiling = scene.isBelow() ? scene.ceiling : Math.max(scene.ceiling, hints.contentTop());
		float[] column = scene.column();
		// 2단 페이지에서 한쪽 단의 캡션이면 옆 단 본문 앞까지만 (가운데선이 아니라 실제 본문 끝 기준)
		float[] limits = twoColumn && column[1] - column[0] < scene.width
			? otherColumnLimits(scene, column)
			: new float[] {0, scene.width};

		// 캡션 위, 위쪽 경계 아래에 있는 그래픽만 후보 (표 영역 제외)
		List<Box> graphics = new ArrayList<>();
		for (Graphic g : scene.graphics) {
			Box b = g.box();
			if (b.bottom() <= cap.top() + 2 && b.top() >= ceiling && !excluded(scene, hints, b)) graphics.add(b);
		}
		List<Box> lines = new ArrayList<>();
		for (Box b : scene.lines) {
			if (b.bottom() <= cap.top() && b.top() >= ceiling && !excluded(scene, hints, b)) lines.add(b);
		}

		// 시작: 캡션과 가로로 겹치면서 바로 위에 붙은 그래픽 (없으면 본문 줄을 넘지 않는 범위에서 조금 더 멀리)
		Box region = seed(scene, graphics, SEED_GAP);
		if (region == null) region = seedBeyondGap(scene, graphics, lines);
		if (region == null) return Optional.empty();

		// 가까운 그래픽·짧은 글자를 더 붙을 것이 없을 때까지 합침
		boolean grown = true;
		while (grown) {
			grown = false;
			for (Box b : graphics) {
				if (region.contains(b) || ownedByOther(scene, b) || !centerWithin(b, limits)) continue;
				// 가까운 그래픽, 또는 캡션 아래 같은 높이에 나란히 놓인 패널 (캡션 하나에 그림 여러 장)
				boolean near = region.distanceTo(b) <= JOIN_GAP;
				boolean sidePanel = region.overlapsVertically(b)
					&& (b.horizontalOverlap(cap) > 0 || inColumn(b, column));
				if (near || sidePanel) {
					region = region.union(b);
					grown = true;
				}
			}
			for (Box b : lines) {
				if (region.contains(b) || region.distanceTo(b) > LINE_GAP || ownedByOther(scene, b)
					|| !centerWithin(b, limits)) continue;
				boolean bodyLike = b.width() >= region.width() * BODY_LINE_RATIO;
				if (bodyLike && !(insideHorizontally(region, b) && region.overlapsVertically(b))) continue;
				region = region.union(b);
				grown = true;
			}
		}

		region = extendToRuleAbove(scene, region, graphics);
		region = new Box(Math.max(region.x0(), limits[0]), region.top(), Math.min(region.x1(), limits[1]), region.bottom());
		if (region.height() < MIN_REGION_HEIGHT || region.width() <= 0) return Optional.empty();

		Box padded = new Box(
			Math.max(limits[0], region.x0() - PADDING),
			Math.max(ceiling, region.top() - PADDING),
			Math.min(limits[1], region.x1() + PADDING),
			Math.min(cap.top(), region.bottom() + PADDING));
		return Optional.of(scene.toPage(padded));
	}

	/** 캡션과 가로로 겹치고 캡션 위 maxGap 안에 있는 그래픽들의 합 (아래쪽 탐색은 다른 캡션의 그림 제외) */
	private static Box seed(CaptionScene scene, List<Box> graphics, float maxGap) {
		Box region = null;
		for (Box b : graphics) {
			if (b.horizontalOverlap(scene.cap) > 0 && scene.cap.top() - b.bottom() <= maxGap
				&& !ownedByOther(scene, b) && !(scene.isBelow() && belongsToFarCaption(scene, b))) {
				region = (region == null) ? b : region.union(b);
			}
		}
		return region;
	}

	/** SEED_GAP 밖, FALLBACK_SEED_GAP 안의 그래픽에서 시작. 사이에 본문 줄이 있으면 시작하지 않음 */
	private static Box seedBeyondGap(CaptionScene scene, List<Box> graphics, List<Box> lines) {
		Box region = seed(scene, graphics, FALLBACK_SEED_GAP);
		if (region == null) return null;
		float[] column = scene.column();
		float bodyWidth = (column[1] - column[0]) * BODY_LINE_RATIO;
		Box start = region;
		boolean bodyBetween = lines.stream().anyMatch(b -> b.top() >= start.bottom() && b.bottom() <= scene.cap.top()
			&& b.horizontalOverlap(scene.cap) > 0 && b.width() >= bodyWidth);
		return bodyBetween ? null : region;
	}

	/**
	 * 아래쪽 탐색에서, 그래픽 너머 가까이에 다른 캡션이 있으면 그 캡션의 그림 (캡션은 보통 그림 아래에 오므로)
	 * - 뒤집은 장면에서는 그 캡션이 그래픽 위쪽에 있다.
	 */
	private static boolean belongsToFarCaption(CaptionScene scene, Box b) {
		for (Box o : scene.otherCaptions) {
			if (o.horizontalOverlap(b) > 0 && o.bottom() <= b.top() + 2 && b.top() - o.bottom() <= SEED_GAP) return true;
		}
		return false;
	}

	/**
	 * 글 상자 그림: 가로선 두 개 사이에 글자만 있는 그림은 캡션 쪽 가로선에서 시작하므로 반대쪽 가로선까지 넓힌다.
	 * - 영역 끝 근처에 영역 너비만큼 긴 가로선이 있을 때만 적용한다.
	 * - 같은 너비의 가로선을 차례로 찾고, 그 사이에 본문 줄(가로선 양 끝까지 닿는 줄)이 있으면 멈춘다.
	 */
	private static Box extendToRuleAbove(CaptionScene scene, Box region, List<Box> graphics) {
		while (true) {
			Box current = region;
			boolean topIsRule = graphics.stream().anyMatch(b -> isRuleLike(b, current)
				&& b.top() >= current.top() - 1 && b.top() - current.top() <= RULE_TOP_BAND);
			if (!topIsRule) return region;

			Box next = null;
			for (Box b : graphics) {
				if (!isRuleLike(b, current) || b.bottom() >= current.top() - 1) continue;
				if (next == null || b.bottom() > next.bottom()) next = b;
			}
			if (next == null || hasBodyLineBetween(scene, next, current)) return region;
			region = region.union(next);
		}
	}

	/**
	 * 2단 페이지에서 옆 단 본문이 시작하는 곳 {왼쪽 한계, 오른쪽 한계}
	 * - 옆 단 본문 줄(단 너비의 절반 이상)의 안쪽 끝 바로 앞까지. 옆 단 본문 줄이 없으면 자르지 않는다.
	 */
	private static float[] otherColumnLimits(CaptionScene scene, float[] column) {
		float left = 0;
		float right = scene.width;
		float mid = scene.width / 2;
		for (Box b : scene.lines) {
			if (b.width() < mid * 0.5f) continue;
			if (column[0] >= mid - 1 && b.x1() <= mid + 5) left = Math.max(left, b.x1() + 1);
			if (column[1] <= mid + 1 && b.x0() >= mid - 5) right = Math.min(right, b.x0() - 1);
		}
		return new float[] {left, right};
	}

	/** 영역 너비의 대부분을 가로지르는 가로선 */
	private static boolean isRuleLike(Box b, Box region) {
		return b.height() <= 2 && b.width() >= region.width() * RULE_WIDTH_RATIO
			&& b.horizontalOverlap(region) >= b.width() * RULE_WIDTH_RATIO;
	}

	private static boolean hasBodyLineBetween(CaptionScene scene, Box rule, Box region) {
		for (Box b : scene.lines) {
			if (b.top() >= rule.bottom() && b.bottom() <= region.top()
				&& b.x0() <= rule.x0() + BODY_LINE_EDGE && b.x1() >= rule.x1() - BODY_LINE_EDGE) return true;
		}
		return false;
	}

	/** 표 영역 등 그림이 아닌 영역 안에 있는지 (상자 가운데 기준) */
	private static boolean excluded(CaptionScene scene, Hints hints, Box b) {
		if (hints.excluded().isEmpty()) return false;
		Box p = scene.toPage(b);
		float cx = (p.x0() + p.x1()) / 2;
		float cy = (p.top() + p.bottom()) / 2;
		return hints.excluded().stream()
			.anyMatch(e -> cx >= e.x0() && cx <= e.x1() && cy >= e.top() && cy <= e.bottom());
	}

	/** 이 캡션과 가로로 겹치지 않으면서 다른 캡션이 더 가깝거나 같은 거리에 있는 것 (나란히 놓인 다른 그림) */
	private static boolean ownedByOther(CaptionScene scene, Box b) {
		return claimedByOtherCaption(scene, b);
	}

	/** 그래픽과 캡션 사이에 이 캡션보다 가깝거나 같은 거리의 다른 캡션이 있으면 그 그림의 것으로 봄 */
	private static boolean claimedByOtherCaption(CaptionScene scene, Box b) {
		float own = scene.cap.top() - b.bottom();
		for (Box o : scene.otherCaptions) {
			// 다른 캡션과 더 많이 겹쳐야 그 캡션 몫 (조금 걸친 것만으로는 아님)
			if (o.horizontalOverlap(b) <= b.horizontalOverlap(scene.cap) || o.top() < b.bottom() - 2) continue;
			if (o.top() - b.bottom() <= own) return true;
		}
		return false;
	}

	/**
	 * 2단 페이지인지: 왼쪽 단과 오른쪽 단에 각각 넉넉한 줄이 있고, 가운데를 가로지르는 긴 줄은 적을 때
	 */
	static boolean isTwoColumn(PageLayout page) {
		float mid = page.width() / 2;
		int left = 0;
		int right = 0;
		int full = 0;
		for (TextLine t : page.lines()) {
			Box b = t.box();
			if (b.width() < page.width() * 0.25f) continue;
			if (b.x1() <= mid + 5) left++;
			else if (b.x0() >= mid - 5) right++;
			else if (b.width() >= page.width() * 0.6f) full++;
		}
		return left >= MIN_COLUMN_LINES && right >= MIN_COLUMN_LINES && full * 2 < Math.min(left, right);
	}

	private static boolean inColumn(Box b, float[] column) {
		return b.x0() >= column[0] && b.x1() <= column[1];
	}

	private static boolean centerWithin(Box b, float[] limits) {
		float cx = (b.x0() + b.x1()) / 2;
		return cx >= limits[0] && cx <= limits[1];
	}

	private static boolean insideHorizontally(Box outer, Box inner) {
		return inner.x0() >= outer.x0() - 1 && inner.x1() <= outer.x1() + 1;
	}
}
