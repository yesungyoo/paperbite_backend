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
        return findDetailed(page, caption, preferred).map(CompositeRegion::region);
    }

    public static Optional<CompositeRegion> findDetailed(PageLayout page, Caption caption, Side preferred) {
        Optional<Box> simple = findSimple(page, caption, preferred);
        if (simple.isPresent()) return simple.map(b -> new CompositeRegion(b, List.of()));
        return findComposite(page, caption);
    }

    private static Optional<Box> findSimple(PageLayout page, Caption caption, Side preferred) {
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
        for (CaptionScene scene : List.of(first, second)) {
            Optional<Box> recovered = recoverRepeatedRectangles(page, caption, scene);
            if (recovered.isPresent()) return recovered;
        }
        return Optional.empty();
    }

    /** Sub-table data bounds are separate from the explanatory text bounds. */
    public record SubTableRegion(String label, Box dataRegion, Box descriptionRegion, String description) {}
    public record CompositeRegion(Box region, List<SubTableRegion> subTables) {
        public CompositeRegion { subTables = List.copyOf(subTables); }
    }

    // V1-4b: conservative fallback for lettered, caption-below multi-panel tables.
    // No global relaxation of BODY_LINE_BETWEEN or changes to normal LINE/SHAPE handling.
    private static final java.util.regex.Pattern SUB_LABEL = java.util.regex.Pattern.compile("^\\s*\\(([a-z])\\)\\s*.+");
    public static Optional<CompositeRegion> findComposite(PageLayout page, Caption caption) {
        CaptionScene scene = CaptionScene.above(page, caption);
        List<Box> available = rules(scene);
        List<TextLine> labels = page.lines().stream().filter(t -> t.box().top() >= scene.ceiling
            && t.box().bottom() <= scene.cap.top() && scene.cap.top() - t.box().top() <= 300
            && t.box().horizontalOverlap(scene.cap) > 0 && SUB_LABEL.matcher(t.text()).matches())
            .sorted(Comparator.comparing(t -> SUB_LABEL.matcher(t.text()).replaceFirst("$1"))).toList();
        log.debug("[TABLE-COMPOSITE-START] caption={} ceiling={} cap={} rules={} labels={}", caption.name(), scene.ceiling, scene.cap, available.size(), labels);
        for (TextLine t : page.lines()) {
            if (t.box().top() >= scene.ceiling && t.box().bottom() <= scene.cap.top()) log.debug("[TABLE-COMPOSITE-LINE] caption={} line={}", caption.name(), t);
        }
        for (Box r : available) log.debug("[TABLE-COMPOSITE-RULE] caption={} rule={}", caption.name(), r);
        if (labels.size() < 2) return compositeReject(caption, "INSUFFICIENT_LABELS");
        List<SubTableRegion> panels = new ArrayList<>();
        for (int i = 0; i < labels.size(); i++) {
            TextLine label = labels.get(i);
            var matcher = SUB_LABEL.matcher(label.text()); matcher.find();
            String id = matcher.group(1);
            if (id.charAt(0) != 'a' + i) return compositeReject(caption, "LABEL_SEQUENCE_" + id);
            Box lb = label.box();
            float left = lb.x0() - 4;
            float limit = page.width();
            float previousBand = scene.ceiling;
            for (TextLine other : labels) {
                Box ob = other.box();
                if (Math.abs(ob.top() - lb.top()) <= 4 && ob.x0() > lb.x0()) limit = Math.min(limit, ob.x0() - 1);
                if (ob.top() < lb.top() - 4) previousBand = Math.max(previousBand, ob.bottom());
            }
            final float rightLimit = limit, lowerBound = previousBand;
            List<Box> candidates = available.stream().filter(r -> Math.abs(r.x0() - lb.x0()) <= 10
                && r.x1() <= rightLimit && r.bottom() <= lb.top() && lb.top() - r.bottom() <= FALLBACK_SEED_GAP
                && r.top() >= lowerBound).sorted(Comparator.comparingDouble(Box::top).reversed()).toList();
            log.debug("[TABLE-COMPOSITE-PANEL] caption={} label={} bounds={} rightLimit={} lowerBound={} candidates={}", caption.name(), id, lb, rightLimit, lowerBound, candidates);
            if (candidates.size() < 2) return compositeReject(caption, "INSUFFICIENT_RULES_" + id);
            Box last = candidates.getFirst(), core = last;
            int count = 1;
            for (Box r : candidates.subList(1, candidates.size())) {
                if (last.top() - r.bottom() > 35 || Math.abs(r.x0() - last.x0()) > 3 || Math.abs(r.x1() - last.x1()) > 3) continue;
                if (r.top() >= last.top() - 1) continue;
                core = core.union(r); last = r; count++;
            }
            if (count < 2) return compositeReject(caption, "RULE_CHAIN_" + id);
            float right = Math.min(rightLimit, Math.max(core.x1(), lb.x1()) + 4);
            float top = core.top() - ROW_GAP;
            Box envelope = new Box(left, Math.max(lowerBound, top), right, lb.top());
            List<Box> cells = scene.lines.stream().filter(envelope::contains).toList();
            List<List<Box>> rows = groupRows(cells);
            log.debug("[TABLE-COMPOSITE-ROWS] caption={} label={} envelope={} rows={}", caption.name(), id, envelope, rows);
            boolean separateCells = rows.stream().filter(r -> r.size() >= 2).count() >= 2
                && rows.stream().anyMatch(r -> rows.stream().anyMatch(a -> a != r && alignedCells(r, a) >= 2));
            boolean mergedRows = !separateCells && hasMergedNumericRows(page, rows, core);
            if (!separateCells && !mergedRows) return compositeReject(caption, "INSUFFICIENT_ROW_STRUCTURE_" + id);
            if (mergedRows) log.debug("[TABLE-COMPOSITE-MERGED-ROWS] caption={} label={}", caption.name(), id);
            Box data = cells.stream().reduce(core, Box::union);
            data = new Box(Math.max(0, data.x0() - PADDING), Math.max(lowerBound, data.top() - PADDING),
                Math.min(rightLimit, data.x1() + PADDING), Math.min(lb.top(), data.bottom() + PADDING));
            Box desc = lb;
            StringBuilder description = new StringBuilder(label.text());
            for (TextLine t : page.lines().stream().sorted(Comparator.comparingDouble(t -> t.box().top())).toList()) {
                Box b = t.box();
                if (b.top() < lb.top() - 1 || b.bottom() > scene.cap.top() || b.x0() < left || b.x1() > right) continue;
                if (t == label || SUB_LABEL.matcher(t.text()).matches()) continue;
                if (b.top() > desc.bottom() + 5 || b.bottom() <= desc.top()) continue;
                // A new horizontal rule starts another panel, not a description continuation.
                Box current = desc;
                if (available.stream().anyMatch(r -> r.top() >= current.bottom() && r.bottom() <= b.top() && r.horizontalOverlap(current) > 0)) continue;
                desc = desc.union(b); description.append(' ').append(t.text());
            }
            panels.add(new SubTableRegion(id, data, desc, description.toString()));
        }
        Box merged = panels.stream().map(p -> p.dataRegion().union(p.descriptionRegion())).reduce(Box::union).orElseThrow();
        if (scene.cap.top() - merged.bottom() > SEED_GAP || merged.top() < scene.ceiling) return compositeReject(caption, "GROUP_BOUNDARY_" + merged);
        // Require distinct panels, no other main caption and no unexplained text in the group.
        for (int i = 0; i < panels.size(); i++) for (int j = i + 1; j < panels.size(); j++) {
            if (panels.get(i).dataRegion().intersects(panels.get(j).dataRegion())) return compositeReject(caption, "OVERLAPPING_PANELS");
        }
        if (scene.otherCaptions.stream().anyMatch(merged::intersects)) return compositeReject(caption, "OTHER_CAPTION");
        for (Box b : scene.lines) {
            if (!merged.intersects(b)) continue;
            if (panels.stream().noneMatch(p -> p.dataRegion().union(p.descriptionRegion()).contains(b))) return compositeReject(caption, "UNOWNED_TEXT_" + b);
        }
        Box result = new Box(Math.max(0, merged.x0() - PADDING), Math.max(scene.ceiling, merged.top() - PADDING),
            Math.min(page.width(), merged.x1() + PADDING), Math.min(scene.cap.top(), merged.bottom() + PADDING));
        log.debug("[TABLE-COMPOSITE-RECOVERY] caption={} panels={} region={}", caption.name(), panels.size(), result);
        for (SubTableRegion p : panels) log.debug("[TABLE-SUBTABLE] caption={} label={} data={} description={}", caption.name(), p.label(), p.dataRegion(), p.descriptionRegion());
        return Optional.of(new CompositeRegion(result, panels));
    }


    // PDFBox may emit several cells as one TextLine. Only use this alternative
    // inside an independently ruled, labelled composite panel.
    private static final java.util.regex.Pattern NUMERIC_TAIL =
        java.util.regex.Pattern.compile("(?:^|\\s)[+-]?\\d+(?:\\.\\d+)?(?:\\s+[+-]?\\d+(?:\\.\\d+)?)+\\s*$");

    static boolean hasMergedNumericRows(PageLayout page, List<List<Box>> rows, Box core) {
        Box previous = null;
        int previousCount = 0;
        for (List<Box> row : rows) {
            if (row.size() != 1) { previous = null; continue; }
            Box b = row.getFirst();
            TextLine line = page.lines().stream().filter(t -> t.box().equals(b)).findFirst().orElse(null);
            if (line == null || b.width() < core.width() * 0.5f
                || b.x0() < core.x0() - PADDING || b.x1() > core.x1() + PADDING) {
                previous = null; continue;
            }
            var m = NUMERIC_TAIL.matcher(line.text());
            if (!m.find()) { previous = null; continue; }
            int count = m.group().trim().split("\\s+").length;
            if (previous != null && count == previousCount
                && Math.abs(previous.x1() - b.x1()) <= COLUMN_ALIGNMENT
                && b.top() - previous.top() >= ROW_Y_TOLERANCE
                && b.top() - previous.bottom() <= ROW_GAP) return true;
            previous = b;
            previousCount = count;
        }
        return false;
    }

    private static Optional<CompositeRegion> compositeReject(Caption caption, String reason) {
        log.debug("[TABLE-COMPOSITE-REJECT] caption={} reason={}", caption.name(), reason);
        return Optional.empty();
    }

    // V1-4a: isolated fallback for repeated, actually stroked rectangular groups.
    private static Optional<Box> recoverRepeatedRectangles(PageLayout page, Caption caption, CaptionScene scene) {
        List<Box> rects = page.graphics().stream().flatMap(g -> g.strokedRectangles().stream())
            .map(scene::toPage).distinct().filter(b -> b.width() >= MIN_RULE_WIDTH && b.height() >= 8
                && b.top() >= scene.ceiling && b.bottom() <= scene.cap.top()
                && b.horizontalOverlap(scene.cap) > 0
                && b.x0() >= scene.column()[0] && b.x1() <= scene.column()[1])
            .sorted(Comparator.comparingDouble(Box::bottom).reversed()).toList();
        for (Box seed : rects) {
            if (scene.cap.top() - seed.bottom() > FALLBACK_SEED_GAP) continue;
            List<Box> cluster = new ArrayList<>();
            cluster.add(seed);
            Box last = seed;
            for (Box b : rects) {
                if (b.bottom() > last.top() + 0.5f) continue;
                if (last.top() - b.bottom() > 2 * ROW_GAP) break;
                if (Math.abs(b.x0() - seed.x0()) > RULE_EDGE_TOLERANCE
                    || Math.abs(b.x1() - seed.x1()) > RULE_EDGE_TOLERANCE
                    || Math.abs(b.height() - seed.height()) > Math.max(3, seed.height() * 0.2f)) continue;
                cluster.add(b); last = b;
            }
            if (cluster.size() < 3) continue;
            Box core = cluster.stream().reduce(Box::union).orElseThrow();
            float left = Math.max(scene.column()[0], core.x0() - ROW_GAP);
            float right = Math.min(scene.column()[1], core.x1() + PADDING);
            Box envelope = new Box(left, Math.max(scene.ceiling, core.top() - FALLBACK_SEED_GAP),
                right, Math.min(scene.cap.top(), core.bottom() + FALLBACK_SEED_GAP));
            float bodyWidth = bodyLineWidth(scene);
            List<List<Box>> rows = groupRows(scene.lines.stream().filter(b ->
                b.horizontalOverlap(core) > 0 || (b.x0() >= left && b.x1() <= core.x0()))
                .filter(b -> b.bottom() >= envelope.top() && b.top() <= envelope.bottom()).toList());
            List<List<Box>> anchors = rows.stream().filter(r -> rowBox(r).bottom() >= core.top()
                && rowBox(r).top() <= core.bottom() && r.size() >= 2 && safeRow(r, envelope, bodyWidth)).toList();
            if (anchors.size() < 3) continue;
            if (rows.stream().filter(r -> { Box b = rowBox(r); return b.top() >= core.top() && b.bottom() <= core.bottom(); })
                .anyMatch(r -> !safeRow(r, envelope, bodyWidth))) continue;
            boolean supported = cluster.stream().allMatch(b -> anchors.stream().filter(r -> {
                Box rb = rowBox(r); return (rb.top() + rb.bottom()) / 2 >= b.top() - 2
                    && (rb.top() + rb.bottom()) / 2 <= b.bottom() + 2;
            }).filter(r -> anchors.stream().anyMatch(a -> a != r && alignedCells(r, a) >= 2)).count() >= 2);
            if (!supported) continue;
            float top = core.top(), bottom = core.bottom();
            // Grow over nearby aligned rows in both directions, including short terminal rows.
            for (boolean towardCaption : new boolean[] {true, false}) {
                List<List<Box>> ordered = towardCaption ? rows : rows.reversed();
                float cursor = towardCaption ? bottom : top;
                int singles = 0;
                for (List<Box> row : ordered) {
                    Box b = rowBox(row);
                    if (towardCaption ? b.bottom() <= cursor : b.top() >= cursor) continue;
                    if (towardCaption ? b.top() > cursor + ROW_GAP : b.bottom() < cursor - ROW_GAP) break;
                    if (!envelope.contains(b) || !safeRow(row, envelope, bodyWidth)) break;
                    int matches = anchors.stream().mapToInt(a -> alignedCells(row, a)).max().orElse(0);
                    if (matches < Math.min(2, row.size())) break;
                    if (row.size() == 1 && ++singles > 3) break;
                    if (row.size() >= 2) singles = 0;
                    cursor = towardCaption ? Math.max(cursor, b.bottom()) : Math.min(cursor, b.top());
                }
                if (towardCaption) bottom = cursor; else top = cursor;
            }
            Box result = new Box(left, Math.max(scene.ceiling, top - PADDING), right,
                Math.min(scene.cap.top(), bottom + PADDING));
            if (scene.otherCaptions.stream().anyMatch(result::intersects)) continue;
            // Reject another table caption closer to the repeated geometry.
            if (page.captions().stream().filter(c -> !c.equals(caption) && c.kind() == CaptionKind.TABLE)
                .anyMatch(c -> scene.toPage(c.box()).horizontalOverlap(core) > 0
                    && scene.toPage(c.box()).distanceTo(core) < scene.cap.distanceTo(core))) continue;
            Box actual = scene.toPage(result);
            log.debug("[TABLE-RECTANGLE-RECOVERY] caption={} direction={} groups={} region={}",
                caption.name(), scene.direction(), cluster.size(), actual);
            return Optional.of(actual);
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
