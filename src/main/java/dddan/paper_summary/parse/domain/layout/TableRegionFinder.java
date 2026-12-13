package dddan.paper_summary.parse.domain.layout;

import lombok.extern.slf4j.Slf4j;
import java.util.ArrayList;
import java.util.Comparator;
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
 * - 기존 양방향 탐색 실패 시 제한적 거리 확장 및 추가 검증을 수행한다.
 */
@Slf4j
public final class TableRegionFinder {

	/** 캡션에서 이 거리 안에 있는 가로선에서 시작 */
	static final float SEED_GAP = 30f;
	/** 기존 양방향 탐색 실패 시에만 적용하는 실험적 상한 */
	static final float FALLBACK_SEED_GAP = 80f;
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
	static final float ROW_Y_TOLERANCE = 3f;
	static final float ROW_GAP = 14f;
	static final float COLUMN_ALIGNMENT = 5f;
	static final float MAX_ROW_EXTENSION = 80f;
	// V1-3a: separate adjacent rule clusters only when a second table caption supports them.
	static final float ADJACENT_RULE_GAP = 40f;
	static final float RULE_EDGE_TOLERANCE = 3f;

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
			log.debug("[TABLE-SEARCH] caption={} page={} direction={}", caption.name(), page.pageNumber(), scene.direction());
			Box seed = seedRule(scene);
			if (seed != null) {
				if (claimedOnPreferredSide(page, caption, preferred, scene, seed)) continue;
				Box base = chain(scene, seed, page, caption);
				Box result = expandTowardCaption(scene, base);
				if (scene == first) result = recoverSingleRuleRows(scene, seed, result);
				log.debug("[TABLE-RESULT] caption={} direction={} seed={} region={}", caption.name(), scene.direction(), scene.toPage(seed), result);
				return Optional.of(result);
			}
			log.debug("[TABLE-NO-SEED] caption={} direction={}", caption.name(), scene.direction());
		}
		// 기존 양방향 탐색이 모두 실패했을 때만 확장한다.
		for (CaptionScene scene : List.of(first, second)) {
			Box seed = seedRule(scene, FALLBACK_SEED_GAP);
			if (seed == null || claimedOnPreferredSide(page, caption, preferred, scene, seed)) continue;
			float bodyWidth = bodyLineWidth(scene);
			if (hasBodyLineBetween(scene, seed, scene.cap, bodyWidth)) {
				log.debug("[TABLE-FALLBACK-REJECT] caption={} direction={} reason=BODY_LINE_BETWEEN", caption.name(), scene.direction());
				continue;
			}
			Box result = chain(scene, seed, page, caption);
			Box normalized = scene.toPage(result);
			// 여백만 있는 선 하나가 아니라, 서로 떨어진 두 가로선과 내부 텍스트를 요구한다.
			boolean anotherRule = rules(scene).stream().anyMatch(r ->
				r.bottom() < seed.top() - 1 && normalized.contains(r)
				&& r.horizontalOverlap(seed) >= Math.min(r.width(), seed.width()) * RULE_OVERLAP_RATIO);
			boolean hasText = scene.lines.stream().anyMatch(b ->
				b.top() >= normalized.top() && b.bottom() <= seed.top()
				&& b.horizontalOverlap(seed) > 0);
			if (!anotherRule || !hasText) {
				if (scene == first && !anotherRule) {
					Box recovered = recoverSingleRuleRows(scene, seed, result);
					if (!recovered.equals(result)) return Optional.of(recovered);
				}
				log.debug("[TABLE-FALLBACK-REJECT] caption={} direction={} reason=INSUFFICIENT_STRUCTURE", caption.name(), scene.direction());
				continue;
			}
			result = expandTowardCaption(scene, result);
			log.debug("[TABLE-FALLBACK-RESULT] caption={} direction={} gap={} region={}", caption.name(), scene.direction(), scene.cap.top() - seed.bottom(), result);
			return Optional.of(result);
		}
		return Optional.empty();
	}

	/** A reverse-direction candidate must not steal a rival's strict preferred seed. */
	private static boolean claimedOnPreferredSide(PageLayout page, Caption caption, Side preferred,
		CaptionScene scene, Box seed) {
		if (scene.direction().equals(preferred.name())) return false;
		Box actual = scene.toPage(seed);
		for (Caption other : page.captions()) {
			if (other.equals(caption) || other.kind() != CaptionKind.TABLE) continue;
			if (actual.horizontalOverlap(other.box()) <= 0) continue;
			CaptionScene rival = preferred == Side.ABOVE ? CaptionScene.above(page, other) : CaptionScene.below(page, other);
			// Compare the same physical rule, not merely two overlapping padded rectangles.
			Box rivalSeed = seedRule(rival);
			if (rivalSeed != null && actual.distanceTo(rival.toPage(rivalSeed)) < 0.01f
				&& Math.abs(actual.x0() - rivalSeed.x0()) < 0.01f
				&& Math.abs(actual.x1() - rivalSeed.x1()) < 0.01f
				&& Math.abs(actual.top() - rival.toPage(rivalSeed).top()) < 0.01f) {
				log.debug("[TABLE-OWNERSHIP-REJECT] caption={} rival={} direction={} seed={}", caption.name(), other.name(), scene.direction(), actual);
				return true;
			}
		}
		return false;
	}

	/** A header separator alone is not a table. Require two consecutive aligned rows
	 * between the separator and caption; preserve the established horizontal envelope. */
	private static Box recoverSingleRuleRows(CaptionScene scene, Box seed, Box pageRegion) {
		Box base = scene.toPage(pageRegion);
		long ruleCount = rules(scene).stream().filter(base::contains).count();
		if (ruleCount != 1) return pageRegion;
		float limit = Math.min(scene.cap.top(), seed.bottom() + FALLBACK_SEED_GAP);
		float bodyWidth = bodyLineWidth(scene);
		List<List<Box>> rows = groupRows(scene.lines.stream()
			.filter(b -> b.top() >= seed.bottom() && b.bottom() <= limit && b.horizontalOverlap(base) > 0).toList());
		List<Box> previous = null;
		float cursor = seed.bottom();
		int count = 0;
		for (List<Box> row : rows) {
			Box bounds = rowBox(row);
			if (bounds.top() - cursor > ROW_GAP || row.size() < 2 || !safeRow(row, base, bodyWidth)
				|| (previous != null && alignedCells(row, previous) < 2)) break;
			if (scene.otherCaptions.stream().anyMatch(c -> c.intersects(new Box(base.x0(), seed.bottom(), base.x1(), bounds.bottom())))) break;
			previous = row;
			cursor = bounds.bottom();
			count++;
		}
		if (count < 2 || cursor <= base.bottom()) return pageRegion;
		float end = Math.min(limit, cursor + PADDING);
		for (List<Box> row : rows) {
			Box bounds = rowBox(row);
			if (bounds.top() >= cursor && bounds.bottom() > cursor) end = Math.min(end, bounds.top());
		}
		Box result = scene.toPage(new Box(base.x0(), base.top(), base.x1(), Math.max(cursor, end)));
		log.debug("[TABLE-SINGLE-RULE-RECOVERY] direction={} rows={} before={} after={}", scene.direction(), count, pageRegion, result);
		return result;
	}

	private static Float seedDistance(CaptionScene scene) {
		Box seed = seedRule(scene);
		return seed == null ? null : scene.cap.top() - seed.bottom();
	}

	/** 캡션 위 SEED_GAP 안에서 캡션과 가장 가까운 가로선 */
	private static Box seedRule(CaptionScene scene) {
		return seedRule(scene, SEED_GAP);
	}

	private static Box seedRule(CaptionScene scene, float maxGap) {
		Box seed = null;
		for (Box r : rules(scene)) {
			float gap = scene.cap.top() - r.bottom();
			float overlap = r.horizontalOverlap(scene.cap);
			log.debug("[TABLE-SEED] direction={} box={} gap={} overlap={} decision={}", scene.direction(), scene.toPage(r), gap, overlap, gap > maxGap ? "GAP_EXCEEDED" : overlap <= 0 ? "NO_OVERLAP" : "PASS");
			if (gap > maxGap || overlap <= 0) continue;
			if (seed == null || r.bottom() > seed.bottom()) seed = r;
		}
		return seed;
	}

	/** 시작 가로선에서 위로 가로선을 이어 붙인 영역 */
	private static Box chain(CaptionScene scene, Box seed, PageLayout page, Caption caption) {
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
			if (next == null || hasBodyLineBetween(scene, next, last, bodyWidth)) {
				log.debug("[TABLE-CHAIN-STOP] direction={} reason={} last={} next={} bodyWidth={}", scene.direction(), next == null ? "NO_NEXT_RULE" : "BODY_LINE_BETWEEN", last, next, bodyWidth);
				break;
			}
			log.debug("[TABLE-CHAIN-JOIN] direction={} last={} next={}", scene.direction(), last, next);
			region = region.union(next);
			last = next;
		}

		// Freeze the rule envelope before text unions; a text line must not bridge adjacent tables.
		float[] fence = lateralFence(scene, page, caption, region);
		// 가로선 사이의 글자가 가로선 밖으로 조금 나온 경우까지 포함
		for (Box b : scene.lines) {
			if (b.top() >= region.top() && b.bottom() <= region.bottom() && b.horizontalOverlap(region) > 0
				&& b.x0() >= fence[0] && b.x1() <= fence[1]) {
				region = region.union(b);
			}
		}

		// 맨 끝 가로선 바깥에 붙은 머리글 줄 (위 괘선 없이 머리글만 있는 표)
		boolean grown = true;
		while (grown) {
			grown = false;
			for (Box b : scene.lines) {
				if (b.bottom() > region.top() || region.top() - b.bottom() > HEADER_GAP || b.top() < scene.ceiling) continue;
				if (b.x0() < region.x0() - PADDING || b.x1() > region.x1() + PADDING
					|| b.x0() < fence[0] || b.x1() > fence[1]) continue;
				if (b.width() >= bodyWidth - BODY_WIDTH_TOLERANCE) continue;
				region = region.union(b);
				grown = true;
			}
		}

		Box padded = new Box(
			Math.max(fence[0], region.x0() - PADDING),
			Math.max(scene.ceiling, region.top() - PADDING),
			Math.min(fence[1], region.x1() + PADDING),
			Math.min(scene.cap.top(), region.bottom() + PADDING));
		return scene.toPage(padded);
	}

	/** Fence only a supported adjacent table, not every caption or page midpoint.
	 * Coordinates are normalized to the scene; the rule envelope itself is never cut.
	 */
	private static float[] lateralFence(CaptionScene scene, PageLayout page, Caption caption,
		Box own) {
		float left = 0, right = scene.width;
		if (own.height() <= 1) return new float[] {left, right};
		for (Caption other : page.captions()) {
			if (other.equals(caption) || other.kind() != CaptionKind.TABLE) continue;
			Box c = scene.toPage(other.box());
			boolean onRight = c.x0() >= scene.cap.x1();
			boolean onLeft = c.x1() <= scene.cap.x0();
			if (!onRight && !onLeft) continue;
			float dy = Math.max(0, Math.max(own.top() - c.bottom(), c.top() - own.bottom()));
			if (dy > FALLBACK_SEED_GAP) continue;
			// Inspect page graphics, not only the current column's filtered rules.
			List<Box> rivals = scene.graphics.stream().filter(g -> g.kind() == GraphicKind.LINE)
				.map(Graphic::box).filter(r -> r.height() <= 2 && r.width() >= MIN_RULE_WIDTH
					&& r.top() >= own.top() - RULE_EDGE_TOLERANCE && r.bottom() <= own.bottom() + RULE_EDGE_TOLERANCE
					&& r.horizontalOverlap(c) >= Math.min(r.width(), c.width()) * RULE_OVERLAP_RATIO
					&& r.horizontalOverlap(own) <= RULE_EDGE_TOLERANCE
					&& (onRight ? Math.abs(r.x0() - own.x1()) <= ADJACENT_RULE_GAP
						: Math.abs(r.x1() - own.x0()) <= ADJACENT_RULE_GAP)).toList();
			boolean repeated = rivals.stream().anyMatch(a -> rivals.stream().anyMatch(b ->
				Math.abs(a.top() - b.top()) > 1 && Math.abs(a.x0() - b.x0()) <= RULE_EDGE_TOLERANCE
					&& Math.abs(a.x1() - b.x1()) <= RULE_EDGE_TOLERANCE));
			if (!repeated) continue;
			if (onRight) right = Math.min(right, own.x1());
			else left = Math.max(left, own.x0());
			log.debug("[TABLE-LATERAL-FENCE] caption={} rival={} direction={} ruleRegion={} left={} right={}",
				caption.name(), other.name(), scene.direction(), scene.toPage(own), left, right);
		}
		return new float[] {left, right};
	}

	/** 기존 영역을 보존하고 캡션 방향의 연속적인 데이터 행만 추가한다.
	 * 아래쪽 탐색도 CaptionScene의 뒤집힌 좌표에서 동일하게 처리한다.
	 */
	private static Box expandTowardCaption(CaptionScene scene, Box pageRegion) {
		Box base = scene.toPage(pageRegion); // flip은 역변환도 동일
		float limit = Math.min(scene.cap.top(), base.bottom() + MAX_ROW_EXTENSION);
		if (limit <= base.bottom()) return pageRegion;
		float bodyWidth = bodyLineWidth(scene);
		List<List<Box>> rows = groupRows(scene.lines.stream()
			.filter(b -> b.top() >= base.top() && b.bottom() <= limit
				&& b.horizontalOverlap(base) > 0).toList());
		List<List<Box>> anchors = rows.stream()
			.filter(row -> rowBox(row).bottom() <= base.bottom()
				&& row.size() >= 2 && safeRow(row, base, bodyWidth)).toList();
		if (anchors.isEmpty()) return pageRegion;
		float bottom = base.bottom();
		float cursor = bottom;
		boolean pendingHeading = false;
		for (List<Box> row : rows) {
			Box bounds = rowBox(row);
			if (bounds.bottom() <= base.bottom()) continue;
			if (bounds.top() - cursor > ROW_GAP || !safeRow(row, base, bodyWidth)
				|| scene.otherCaptions.stream().anyMatch(c -> c.intersects(
					new Box(base.x0(), base.bottom(), base.x1(), bounds.bottom())))) {
				log.debug("[TABLE-ROW-STOP] direction={} reason=BOUNDARY_OR_GAP row={}", scene.direction(), scene.toPage(bounds));
				break;
			}
			if (row.size() >= 2 && anchors.stream().anyMatch(a -> alignedCells(row, a) >= 2)) {
				bottom = bounds.bottom();
				cursor = bottom;
				pendingHeading = false;
				log.debug("[TABLE-ROW-ACCEPT] direction={} row={}", scene.direction(), scene.toPage(bounds));
			} else if (!pendingHeading && row.size() == 1 && bounds.width() < base.width() * 0.5f
				&& anchors.stream().anyMatch(a -> alignedCells(row, a) >= 1)) {
				// 그룹 제목은 다음 데이터 행이 확인될 때만 함께 포함한다.
				pendingHeading = true;
				cursor = bounds.bottom();
			} else {
				log.debug("[TABLE-ROW-STOP] direction={} reason=NO_COLUMN_ALIGNMENT row={}", scene.direction(), scene.toPage(bounds));
				break;
			}
		}
		if (bottom <= base.bottom()) return pageRegion;
		// 마지막 데이터 행과 가까운 닫는 괘선까지 포함 (기존 가로 범위 유지).
		float edge = bottom;
		for (Box rule : rules(scene)) {
			if (rule.top() >= bottom && rule.bottom() <= Math.min(limit, bottom + HEADER_GAP)
				&& rule.horizontalOverlap(base) >= base.width() * 0.7f) edge = Math.max(edge, rule.bottom());
		}
		float end = Math.min(limit, edge + PADDING);
		// 여백이 다른 캡션 또는 거부된 다음 텍스트 줄을 침범하지 않도록 제한.
		for (Box c : scene.otherCaptions) if (c.top() >= bottom && c.horizontalOverlap(base) > 0) end = Math.min(end, c.top());
		for (List<Box> row : rows) {
			Box b = rowBox(row);
			if (b.top() >= bottom && b.bottom() > bottom) end = Math.min(end, b.top());
		}
		Box result = scene.toPage(new Box(base.x0(), base.top(), base.x1(), Math.max(bottom, end)));
		log.debug("[TABLE-ROW-EXPANSION] direction={} before={} after={}", scene.direction(), pageRegion, result);
		return result;
	}

	private static List<List<Box>> groupRows(List<Box> boxes) {
		List<List<Box>> rows = new ArrayList<>();
		for (Box b : boxes.stream().sorted(Comparator.comparingDouble(Box::top)).toList()) {
			if (rows.isEmpty() || b.top() - rows.getLast().getFirst().top() > ROW_Y_TOLERANCE)
				rows.add(new ArrayList<>());
			rows.getLast().add(b);
		}
		return rows;
	}

	private static Box rowBox(List<Box> row) {
		return row.stream().reduce(Box::union).orElseThrow();
	}

	private static boolean safeRow(List<Box> row, Box base, float bodyWidth) {
		return row.stream().allMatch(b -> b.x0() >= base.x0() && b.x1() <= base.x1()
			&& b.width() < bodyWidth - BODY_WIDTH_TOLERANCE);
	}

	private static int alignedCells(List<Box> row, List<Box> anchor) {
		boolean[] used = new boolean[anchor.size()];
		int matches = 0;
		for (Box b : row) {
			for (int i = 0; i < anchor.size(); i++) {
				Box a = anchor.get(i);
				if (!used[i] && (Math.abs(a.x0() - b.x0()) <= COLUMN_ALIGNMENT
					|| Math.abs(a.x1() - b.x1()) <= COLUMN_ALIGNMENT)) {
					used[i] = true;
					matches++;
					break;
				}
			}
		}
		return matches;
	}

	/** 캡션 위, 탐색 경계 아래의 가로선 (캡션과 같은 단) */
	private static List<Box> rules(CaptionScene scene) {
		float[] column = scene.column();
		List<Box> rules = new ArrayList<>();
		for (Graphic g : scene.graphics) {
			Box b = g.box();
			float inColumn = Math.max(0, Math.min(b.x1(), column[1]) - Math.max(b.x0(), column[0]));
			String reason = g.kind() != GraphicKind.LINE ? "NOT_LINE" : b.height() > 2 ? "TOO_THICK" : b.width() < MIN_RULE_WIDTH ? "TOO_SHORT" : b.bottom() > scene.cap.top() ? "WRONG_SIDE" : b.top() < scene.ceiling ? "BEYOND_CEILING" : inColumn < b.width() * 0.5f ? "OUTSIDE_COLUMN" : "PASS";
			log.debug("[TABLE-RULE] direction={} kind={} box={} width={} height={} columnOverlap={} decision={}", scene.direction(), g.kind(), scene.toPage(b), b.width(), b.height(), inColumn, reason);
			if (g.kind() != GraphicKind.LINE || b.height() > 2 || b.width() < MIN_RULE_WIDTH) continue;
			if (b.bottom() > scene.cap.top() || b.top() < scene.ceiling) continue;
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
