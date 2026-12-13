package dddan.paper_summary.parse.domain.layout;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * 그림 캡션 위의 그림 영역을 찾는다.
 * - 캡션 바로 위에 붙은 그래픽 객체(선·도형·이미지)에서 시작해, 가까이 붙은 그래픽을 차례로 합친다.
 * - 그래픽 사이의 짧은 글자(축 이름, 범례 등)도 함께 합친다. 본문처럼 긴 줄은 합치지 않는다.
 * - 같은 높이에 나란히 놓인 패널은 거리가 멀어도 합친다. (캡션과 같은 단 안에서, 다른 캡션의 그림이 아닌 것만)
 * - 위쪽 끝은 같은 페이지에서 이 캡션 위에 있는 다른 캡션까지다. (다른 그림·표를 넘지 않도록)
 * - 캡션 위에 그래픽이 없으면 영역을 찾지 못한 것으로 본다.
 */
public final class FigureRegionFinder {

	/** 캡션 위쪽 이 거리 안에 있는 그래픽에서 시작 */
	static final float SEED_GAP = 24f;
	/** 영역과 이 거리 안에 있는 그래픽은 같은 그림으로 합침 */
	static final float JOIN_GAP = 10f;
	/** 영역과 이 거리 안에 있는 글자 줄은 같은 그림으로 합침 (축 이름·범례) */
	static final float LINE_GAP = 6f;
	/** 캡션 다음 줄로 이어 보는 줄 간격 */
	static final float CAPTION_LINE_GAP = 7f;
	/** 영역 너비 대비 이 비율 이상인 글자 줄은 본문으로 보고 합치지 않음 */
	static final float BODY_LINE_RATIO = 0.6f;
	/** 글 상자 그림의 위·아래 가로선으로 볼 너비 비율 */
	static final float RULE_WIDTH_RATIO = 0.9f;
	/** 영역 위쪽 끝에서 이 거리 안에 가로선이 있으면 글 상자 그림으로 봄 */
	static final float RULE_TOP_BAND = 12f;
	/** 가로선 양 끝에서 이 거리 안까지 닿는 줄은 본문 줄로 봄 */
	static final float BODY_LINE_EDGE = 5f;
	/** 잘라낼 때 영역 바깥 여백 */
	static final float PADDING = 3f;

	private FigureRegionFinder() {
	}

	public static Optional<Box> find(PageLayout page, Caption caption) {
		Box cap = caption.box();
		float ceiling = ceiling(page, caption);
		float[] column = column(page, cap);

		// 캡션 위, 위쪽 경계 아래에 있는 그래픽만 후보
		List<Box> graphics = new ArrayList<>();
		for (Graphic g : page.graphics()) {
			Box b = g.box();
			if (b.bottom() <= cap.top() + 2 && b.top() >= ceiling) graphics.add(b);
		}

		// 시작: 캡션과 가로로 겹치면서 바로 위에 붙은 그래픽
		Box region = null;
		for (Box b : graphics) {
			if (b.horizontalOverlap(cap) > 0 && cap.top() - b.bottom() <= SEED_GAP) {
				region = (region == null) ? b : region.union(b);
			}
		}
		if (region == null) return Optional.empty();

		// 가까운 그래픽·짧은 글자를 더 붙을 것이 없을 때까지 합침
		List<Box> lines = new ArrayList<>();
		for (TextLine t : page.lines()) {
			Box b = t.box();
			if (b.bottom() <= cap.top() && b.top() >= ceiling) lines.add(b);
		}
		boolean grown = true;
		while (grown) {
			grown = false;
			for (Box b : graphics) {
				if (contains(region, b)) continue;
				// 가까운 그래픽, 또는 캡션 아래 같은 높이에 나란히 놓인 패널 (캡션 하나에 그림 여러 장)
				boolean near = gap(region, b) <= JOIN_GAP;
				boolean sidePanel = overlapsVertically(region, b)
					&& (b.horizontalOverlap(cap) > 0 || (inColumn(b, column) && !claimedByOtherCaption(page, caption, b)));
				if (near || sidePanel) {
					region = region.union(b);
					grown = true;
				}
			}
			for (Box b : lines) {
				if (contains(region, b) || gap(region, b) > LINE_GAP) continue;
				if (b.width() >= region.width() * BODY_LINE_RATIO && !insideHorizontally(region, b)) continue;
				if (b.width() >= region.width() * BODY_LINE_RATIO && !overlapsVertically(region, b)) continue;
				region = region.union(b);
				grown = true;
			}
		}

		region = extendToRuleAbove(page, region, graphics);

		Box padded = new Box(
			Math.max(0, region.x0() - PADDING),
			Math.max(ceiling, region.top() - PADDING),
			Math.min(page.width(), region.x1() + PADDING),
			Math.min(cap.top(), region.bottom() + PADDING));
		return Optional.of(padded);
	}

	/**
	 * 글 상자 그림: 가로선 두 개 사이에 글자만 있는 그림은 아래 가로선에서 시작하므로 위 가로선까지 넓힌다.
	 * - 영역 위쪽 끝 근처에 영역 너비만큼 긴 가로선이 있을 때만 적용한다.
	 * - 위로 올라가며 같은 너비의 가로선을 찾고, 그 사이에 본문 줄(가로선 양 끝까지 닿는 줄)이 있으면 멈춘다.
	 */
	private static Box extendToRuleAbove(PageLayout page, Box region, List<Box> graphics) {
		while (true) {
			Box current = region;
			boolean topIsRule = graphics.stream().anyMatch(b -> isRuleLike(b, current) && b.top() >= current.top() - 1 && b.top() - current.top() <= RULE_TOP_BAND);
			if (!topIsRule) return region;

			Box next = null;
			for (Box b : graphics) {
				if (!isRuleLike(b, current) || b.bottom() >= current.top() - 1) continue;
				if (next == null || b.bottom() > next.bottom()) next = b;
			}
			if (next == null || hasBodyLineBetween(page, next, current)) return region;
			region = region.union(next);
		}
	}

	/** 영역 너비의 대부분을 가로지르는 가로선 */
	private static boolean isRuleLike(Box b, Box region) {
		return b.height() <= 2 && b.width() >= region.width() * RULE_WIDTH_RATIO
			&& b.horizontalOverlap(region) >= b.width() * RULE_WIDTH_RATIO;
	}

	private static boolean hasBodyLineBetween(PageLayout page, Box rule, Box region) {
		for (TextLine t : page.lines()) {
			Box b = t.box();
			if (b.top() >= rule.bottom() && b.bottom() <= region.top()
				&& b.x0() <= rule.x0() + BODY_LINE_EDGE && b.x1() >= rule.x1() - BODY_LINE_EDGE) return true;
		}
		return false;
	}

	/**
	 * 캡션이 놓인 단의 가로 범위
	 * - 캡션이 페이지 가운데를 가로지르면 페이지 전체, 아니면 왼쪽 또는 오른쪽 절반
	 */
	private static float[] column(PageLayout page, Box cap) {
		float mid = page.width() / 2;
		if (cap.x1() <= mid) return new float[] {0, mid};
		if (cap.x0() >= mid) return new float[] {mid, page.width()};
		return new float[] {0, page.width()};
	}

	private static boolean inColumn(Box b, float[] column) {
		return b.x0() >= column[0] && b.x1() <= column[1];
	}

	/** 그래픽 바로 아래에 이 캡션보다 가깝거나 같은 거리의 다른 캡션이 있으면 그 그림의 것으로 봄 */
	private static boolean claimedByOtherCaption(PageLayout page, Caption caption, Box b) {
		float own = caption.box().top() - b.bottom();
		for (Caption other : page.captions()) {
			Box o = other.box();
			if (other == caption || o.horizontalOverlap(b) <= 0 || o.top() < b.bottom() - 2) continue;
			if (o.top() - b.bottom() <= own) return true;
		}
		return false;
	}

	/** 이 캡션 위에서 가장 가까운 다른 캡션 문단의 아래쪽 (없으면 0) */
	private static float ceiling(PageLayout page, Caption caption) {
		Box cap = caption.box();
		float ceiling = 0;
		for (Caption other : page.captions()) {
			Box o = other.box();
			if (other == caption || o.bottom() > cap.top()) continue;
			if (o.horizontalOverlap(cap) > 0) ceiling = Math.max(ceiling, captionBottom(page, o, cap.top()));
		}
		return ceiling;
	}

	/** 캡션 첫 줄에서 이어지는 줄들까지 포함한 캡션 문단의 아래쪽 (limit 위까지만) */
	private static float captionBottom(PageLayout page, Box first, float limit) {
		float bottom = first.bottom();
		boolean extended = true;
		while (extended) {
			extended = false;
			for (TextLine t : page.lines()) {
				Box b = t.box();
				if (b.top() > bottom && b.top() - bottom <= CAPTION_LINE_GAP && b.bottom() <= limit
					&& b.horizontalOverlap(first) > 0) {
					bottom = b.bottom();
					extended = true;
				}
			}
		}
		return bottom;
	}

	/** 두 영역 사이 거리 (겹치면 0) */
	static float gap(Box a, Box b) {
		float dx = Math.max(0, Math.max(a.x0() - b.x1(), b.x0() - a.x1()));
		float dy = Math.max(0, Math.max(a.top() - b.bottom(), b.top() - a.bottom()));
		return Math.max(dx, dy);
	}

	private static boolean contains(Box outer, Box inner) {
		return inner.x0() >= outer.x0() && inner.x1() <= outer.x1()
			&& inner.top() >= outer.top() && inner.bottom() <= outer.bottom();
	}

	private static boolean insideHorizontally(Box outer, Box inner) {
		return inner.x0() >= outer.x0() - 1 && inner.x1() <= outer.x1() + 1;
	}

	private static boolean overlapsVertically(Box a, Box b) {
		return a.top() < b.bottom() && b.top() < a.bottom();
	}
}
