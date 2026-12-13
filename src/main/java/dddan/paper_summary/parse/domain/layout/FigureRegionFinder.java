package dddan.paper_summary.parse.domain.layout;

import lombok.extern.slf4j.Slf4j;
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
 */
@Slf4j
public final class FigureRegionFinder {

	/** 캡션에서 이 거리 안에 있는 그래픽에서 시작 */
	static final float SEED_GAP = 24f;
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
	/** 잘라낼 때 영역 바깥 여백 */
	static final float PADDING = 3f;

	private FigureRegionFinder() {
	}

	public static Optional<Box> find(PageLayout page, Caption caption) {
		log.debug("[FIGURE-SEARCH] caption={} page={} direction=ABOVE", caption.name(), page.pageNumber());
		Optional<Box> above = find(CaptionScene.above(page, caption));
		if (above.isPresent()) return above;
		log.debug("[FIGURE-SEARCH] caption={} page={} direction=BELOW", caption.name(), page.pageNumber());
		return find(CaptionScene.below(page, caption));
	}

	/** 장면 안에서 캡션 위쪽 그림 영역 (원래 페이지 좌표로 반환) */
	private static Optional<Box> find(CaptionScene scene) {
		Box cap = scene.cap;
		float ceiling = scene.ceiling;
		float[] column = scene.column();

		// 캡션 위, 위쪽 경계 아래에 있는 그래픽만 후보
		List<Box> graphics = new ArrayList<>();
		for (Graphic g : scene.graphics) {
			Box b = g.box();
			log.debug("[FIGURE-CANDIDATE] direction={} kind={} box={} decision={}", scene.direction(), g.kind(), scene.toPage(b), b.bottom() > cap.top() + 2 ? "WRONG_SIDE" : b.top() < ceiling ? "BEYOND_CEILING" : "PASS");
			if (b.bottom() <= cap.top() + 2 && b.top() >= ceiling) graphics.add(b);
		}

		// 시작: 캡션과 가로로 겹치면서 바로 위에 붙은 그래픽
		Box region = null;
		for (Box b : graphics) {
			log.debug("[FIGURE-SEED] direction={} box={} gap={} overlap={} decision={}", scene.direction(), scene.toPage(b), cap.top() - b.bottom(), b.horizontalOverlap(cap), b.horizontalOverlap(cap) <= 0 ? "NO_OVERLAP" : cap.top() - b.bottom() > SEED_GAP ? "GAP_EXCEEDED" : "PASS");
			if (b.horizontalOverlap(cap) > 0 && cap.top() - b.bottom() <= SEED_GAP) {
				region = (region == null) ? b : region.union(b);
			}
		}
		if (region == null) {
			log.debug("[FIGURE-NO-SEED] direction={} candidates={}", scene.direction(), graphics.size());
			return Optional.empty();
		}
		log.debug("[FIGURE-SEED-REGION] direction={} region={}", scene.direction(), scene.toPage(region));

		// 가까운 그래픽·짧은 글자를 더 붙을 것이 없을 때까지 합침
		List<Box> lines = new ArrayList<>();
		for (Box b : scene.lines) {
			if (b.bottom() <= cap.top() && b.top() >= ceiling) lines.add(b);
		}
		boolean grown = true;
		while (grown) {
			grown = false;
			for (Box b : graphics) {
				if (region.contains(b)) continue;
				// 가까운 그래픽, 또는 캡션 아래 같은 높이에 나란히 놓인 패널 (캡션 하나에 그림 여러 장)
				boolean near = region.distanceTo(b) <= JOIN_GAP;
				boolean sidePanel = region.overlapsVertically(b)
					&& (b.horizontalOverlap(cap) > 0 || (inColumn(b, column) && !claimedByOtherCaption(scene, b)));
				if (log.isDebugEnabled()) log.debug("[FIGURE-JOIN] direction={} region={} candidate={} distance={} near={} sidePanel={} claimedByOther={} accepted={}", scene.direction(), scene.toPage(region), scene.toPage(b), region.distanceTo(b), near, sidePanel, claimedByOtherCaption(scene, b), near || sidePanel);
				if (near || sidePanel) {
					region = region.union(b);
					grown = true;
				}
			}
			for (Box b : lines) {
				if (region.contains(b) || region.distanceTo(b) > LINE_GAP) continue;
				boolean bodyLike = b.width() >= region.width() * BODY_LINE_RATIO;
				if (bodyLike && !(insideHorizontally(region, b) && region.overlapsVertically(b))) continue;
				region = region.union(b);
				grown = true;
			}
		}

		region = extendToRuleAbove(scene, region, graphics);

		Box padded = new Box(
			Math.max(0, region.x0() - PADDING),
			Math.max(ceiling, region.top() - PADDING),
			Math.min(scene.width, region.x1() + PADDING),
			Math.min(cap.top(), region.bottom() + PADDING));
		log.debug("[FIGURE-RESULT] direction={} region={} width={} height={}", scene.direction(), scene.toPage(padded), padded.width(), padded.height());
		return Optional.of(scene.toPage(padded));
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

	private static boolean inColumn(Box b, float[] column) {
		return b.x0() >= column[0] && b.x1() <= column[1];
	}

	/** 그래픽과 캡션 사이에 이 캡션보다 가깝거나 같은 거리의 다른 캡션이 있으면 그 그림의 것으로 봄 */
	private static boolean claimedByOtherCaption(CaptionScene scene, Box b) {
		float own = scene.cap.top() - b.bottom();
		for (Box o : scene.otherCaptions) {
			if (o.horizontalOverlap(b) <= 0 || o.top() < b.bottom() - 2) continue;
			if (o.top() - b.bottom() <= own) return true;
		}
		return false;
	}

	private static boolean insideHorizontally(Box outer, Box inner) {
		return inner.x0() >= outer.x0() - 1 && inner.x1() <= outer.x1() + 1;
	}
}
