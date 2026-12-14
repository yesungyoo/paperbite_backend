package dddan.paper_summary.parse.domain.layout;

import lombok.extern.slf4j.Slf4j;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 표 캡션의 표 영역을 찾는다.
 * - 표는 가로선(괘선)으로 경계를 그린다는 점을 이용한다.
 * - 캡션 위·아래 중 문서에서 표가 주로 놓인 쪽을 먼저 찾고, 없으면 반대쪽을 찾는다.
 *   (캡션이 표 위에 오는 형식과 아래에 오는 형식 모두)
 * - 그 가로선에서 캡션 반대쪽으로 가로선을 차례로 이어 붙인다.
 *   가로선 사이에 본문 줄이 있거나 다른 캡션을 만나면 멈춘다.
 * - 기본 탐색이 실패했을 때만 아래 대체 경로를 차례로 시도한다. (기본 탐색 결과는 바꾸지 않음)
 *   1) 시작 가로선 거리를 넓혀 다시 찾기 (가로선 두 개와 그 사이 글자가 있어야 함)
 *   2) 같은 모양으로 반복되는 사각형 테두리 묶음 찾기
 *   3) (a)(b)… 라벨이 붙은 하위표 묶음 찾기
 */
@Slf4j
public final class TableRegionFinder {

	/** 캡션에서 이 거리 안에 있는 가로선에서 시작 */
	static final float SEED_GAP = 30f;
	/** 기본 탐색이 실패했을 때만 쓰는 시작 가로선 거리 */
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
	/** 이 높이 차이 안의 글자 상자는 같은 행 */
	static final float ROW_Y_TOLERANCE = 3f;
	/** 이어지는 행 사이의 최대 간격 */
	static final float ROW_GAP = 14f;
	/** 칸 왼쪽 또는 오른쪽 끝이 이 차이 안이면 같은 열 */
	static final float COLUMN_ALIGNMENT = 5f;
	/** 가로선 영역 밖으로 행을 더 붙일 수 있는 최대 거리 */
	static final float MAX_ROW_EXTENSION = 80f;
	/** 나란히 놓인 옆 표의 가로선으로 볼 최대 가로 간격 */
	static final float ADJACENT_RULE_GAP = 40f;
	/** 가로선 끝 위치를 같다고 볼 오차 */
	static final float RULE_EDGE_TOLERANCE = 3f;

	/** 하위표 라벨 줄: "(a) 설명..." */
	private static final Pattern SUB_LABEL = Pattern.compile("^\\s*\\(([a-z])\\)\\s*.+");
	/** 줄 끝에 숫자가 두 개 이상 이어짐 (여러 칸이 한 줄로 합쳐진 행) */
	private static final Pattern NUMERIC_TAIL =
		Pattern.compile("(?:^|\\s)[+-]?\\d+(?:\\.\\d+)?(?:\\s+[+-]?\\d+(?:\\.\\d+)?)+\\s*$");

	private TableRegionFinder() {
	}

	/** 캡션 기준으로 표가 놓인 쪽 */
	public enum Side { ABOVE, BELOW }

	/** 하위표 하나: 데이터 영역과 설명 문단 영역을 따로 둔다. */
	public record SubTableRegion(String label, Box dataRegion, Box descriptionRegion, String description) {
	}

	/** 표 전체 영역과 하위표 영역 (하위표가 없으면 빈 목록) */
	public record CompositeRegion(Box region, List<SubTableRegion> subTables) {
		public CompositeRegion {
			subTables = List.copyOf(subTables);
		}
	}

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
		return find(page, caption, preferred, BodyLinePositions.UNKNOWN);
	}

	public static Optional<Box> find(PageLayout page, Caption caption, Side preferred, BodyLinePositions body) {
		return findDetailed(page, caption, preferred, body).map(CompositeRegion::region);
	}

	public static Optional<CompositeRegion> findDetailed(PageLayout page, Caption caption, Side preferred) {
		return findDetailed(page, caption, preferred, BodyLinePositions.UNKNOWN);
	}

	/**
	 * 표 영역과 하위표 영역. 일반 표로 찾지 못했을 때만 하위표 묶음을 찾는다.
	 * - body: 문서의 본문 줄 위치. 가로선 사이의 줄이 본문인지 가릴 때 쓴다. (모르면 페이지 단위 본문 줄 너비)
	 */
	public static Optional<CompositeRegion> findDetailed(PageLayout page, Caption caption, Side preferred,
		BodyLinePositions body) {
		Optional<Box> simple = findSimple(page, caption, preferred, body);
		if (simple.isPresent()) return simple.map(b -> new CompositeRegion(b, List.of()));
		Optional<CompositeRegion> composite = findComposite(page, caption);
		if (composite.isPresent()) return composite;
		// 마지막 대체 경로: 문서의 주된 방향에서 열린 세로 구분선 표만 복구한다.
		CaptionScene scene = preferred == Side.ABOVE ? CaptionScene.above(page, caption) : CaptionScene.below(page, caption);
		return OpenGridRecovery.find(scene).map(b -> {
			log.debug("[TABLE-OPEN-GRID-RESULT] caption={} side={} region={}", caption.name(), preferred, b);
			return new CompositeRegion(b, List.of());
		});
	}

	private static Optional<Box> findSimple(PageLayout page, Caption caption, Side preferred, BodyLinePositions body) {
		CaptionScene first = preferred == Side.ABOVE ? CaptionScene.above(page, caption) : CaptionScene.below(page, caption);
		CaptionScene second = preferred == Side.ABOVE ? CaptionScene.below(page, caption) : CaptionScene.above(page, caption);

		// 기본 탐색
		for (CaptionScene scene : List.of(first, second)) {
			Box seed = seedRule(scene);
			if (seed == null) continue;
			if (claimedOnPreferredSide(page, caption, preferred, scene, seed)) continue;

			Box base = chain(scene, seed, page, caption, body);
			Box result = expandTowardCaption(scene, base);
			if (scene == first) result = recoverSingleRuleRows(scene, seed, result);
			result = TrailingRowRecovery.extend(scene, result, body);
			log.debug("[TABLE-RESULT] caption={} side={} region={}", caption.name(), side(scene), result);
			return Optional.of(result);
		}

		// 대체 1: 시작 가로선 거리를 넓혀 다시 찾기
		for (CaptionScene scene : List.of(first, second)) {
			Box seed = seedRule(scene, FALLBACK_SEED_GAP);
			if (seed == null || claimedOnPreferredSide(page, caption, preferred, scene, seed)) continue;
			float bodyWidth = bodyLineWidth(scene);
			// 완화된 경로라 보수적으로: 본문 위치와 맞는 줄 또는 본문 줄 너비 이상인 줄이 있으면 쓰지 않는다
			if (hasBodyLineBetween(scene, seed, scene.cap, bodyWidth, body)
				|| hasBodyLineBetween(scene, seed, scene.cap, bodyWidth, BodyLinePositions.UNKNOWN)) continue;

			Box result = chain(scene, seed, page, caption, body);
			Box normalized = scene.toPage(result);
			// 여백만 있는 가로선 하나가 아니라, 서로 떨어진 두 가로선과 그 사이 글자가 있어야 한다.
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
				continue;
			}
			result = expandTowardCaption(scene, result);
			result = TrailingRowRecovery.extend(scene, result, body);
			log.debug("[TABLE-FALLBACK-RESULT] caption={} side={} region={}", caption.name(), side(scene), result);
			return Optional.of(result);
		}

		// 대체 2: 반복되는 사각형 테두리 묶음
		for (CaptionScene scene : List.of(first, second)) {
			Optional<Box> recovered = recoverRepeatedRectangles(page, caption, scene);
			if (recovered.isPresent()) return recovered;
		}
		return Optional.empty();
	}

	/**
	 * 대체 3: 캡션 위에 (a)(b)… 라벨이 붙은 하위표들이 모여 있는 표
	 * - 라벨마다 바로 위의 가로선 두 개 이상과 열이 맞는 행이 있어야 한다.
	 * - 하위표끼리 겹치거나, 다른 캡션이 끼거나, 어느 하위표에도 속하지 않는 글자가 있으면 포기한다.
	 * - 일반 표 탐색의 조건(본문 줄 판정, 가로선 종류)은 바꾸지 않는다.
	 */
	public static Optional<CompositeRegion> findComposite(PageLayout page, Caption caption) {
		CaptionScene scene = CaptionScene.above(page, caption);
		List<Box> available = rules(scene);
		List<TextLine> labels = page.lines().stream()
			.filter(t -> t.box().top() >= scene.ceiling
				&& t.box().bottom() <= scene.cap.top()
				&& scene.cap.top() - t.box().top() <= 300
				&& t.box().horizontalOverlap(scene.cap) > 0
				&& SUB_LABEL.matcher(t.text()).matches())
			.sorted(Comparator.comparing(t -> SUB_LABEL.matcher(t.text()).replaceFirst("$1")))
			.toList();
		if (labels.size() < 2) return compositeReject(caption, "INSUFFICIENT_LABELS");

		List<SubTableRegion> panels = new ArrayList<>();
		for (int i = 0; i < labels.size(); i++) {
			TextLine label = labels.get(i);
			Matcher matcher = SUB_LABEL.matcher(label.text());
			matcher.find();
			String id = matcher.group(1);
			if (id.charAt(0) != 'a' + i) return compositeReject(caption, "LABEL_SEQUENCE_" + id);

			// 같은 높이의 오른쪽 라벨 앞까지, 위쪽 라벨 줄 아래까지가 이 하위표의 범위
			Box lb = label.box();
			float left = lb.x0() - 4;
			float limit = page.width();
			float previousBand = scene.ceiling;
			for (TextLine other : labels) {
				Box ob = other.box();
				if (Math.abs(ob.top() - lb.top()) <= 4 && ob.x0() > lb.x0()) limit = Math.min(limit, ob.x0() - 1);
				if (ob.top() < lb.top() - 4) previousBand = Math.max(previousBand, ob.bottom());
			}
			final float rightLimit = limit;
			final float lowerBound = previousBand;

			// 라벨 바로 위에서 왼쪽 끝이 라벨과 맞는 가로선들
			List<Box> candidates = available.stream()
				.filter(r -> Math.abs(r.x0() - lb.x0()) <= 10
					&& r.x1() <= rightLimit
					&& r.bottom() <= lb.top()
					&& lb.top() - r.bottom() <= FALLBACK_SEED_GAP
					&& r.top() >= lowerBound)
				.sorted(Comparator.comparingDouble(Box::top).reversed())
				.toList();
			if (candidates.size() < 2) return compositeReject(caption, "INSUFFICIENT_RULES_" + id);

			// 양 끝이 같은 가로선만 위로 이어 붙인다.
			Box last = candidates.getFirst();
			Box core = last;
			int count = 1;
			for (Box r : candidates.subList(1, candidates.size())) {
				if (last.top() - r.bottom() > 35 || Math.abs(r.x0() - last.x0()) > 3 || Math.abs(r.x1() - last.x1()) > 3) continue;
				if (r.top() >= last.top() - 1) continue;
				core = core.union(r);
				last = r;
				count++;
			}
			if (count < 2) return compositeReject(caption, "RULE_CHAIN_" + id);

			float right = Math.min(rightLimit, Math.max(core.x1(), lb.x1()) + 4);
			float top = core.top() - ROW_GAP;
			Box envelope = new Box(left, Math.max(lowerBound, top), right, lb.top());
			List<Box> cells = scene.lines.stream().filter(envelope::contains).toList();
			List<List<Box>> rows = groupRows(cells);

			// 칸이 나뉜 행이 열을 맞춰 두 줄 이상 있거나, 숫자 칸이 한 줄로 합쳐진 행이 이어져야 한다.
			boolean separateCells = rows.stream().filter(r -> r.size() >= 2).count() >= 2
				&& rows.stream().anyMatch(r -> rows.stream().anyMatch(a -> a != r && alignedCells(r, a) >= 2));
			boolean mergedRows = !separateCells && hasMergedNumericRows(page, rows, core);
			if (!separateCells && !mergedRows) return compositeReject(caption, "INSUFFICIENT_ROW_STRUCTURE_" + id);

			Box data = cells.stream().reduce(core, Box::union);
			data = new Box(
				Math.max(0, data.x0() - PADDING),
				Math.max(lowerBound, data.top() - PADDING),
				Math.min(rightLimit, data.x1() + PADDING),
				Math.min(lb.top(), data.bottom() + PADDING));

			// 라벨 줄에서 시작해 바로 이어지는 줄을 설명 문단으로 모은다.
			Box desc = lb;
			StringBuilder description = new StringBuilder(label.text());
			for (TextLine t : page.lines().stream().sorted(Comparator.comparingDouble(t -> t.box().top())).toList()) {
				Box b = t.box();
				if (b.top() < lb.top() - 1 || b.bottom() > scene.cap.top() || b.x0() < left || b.x1() > right) continue;
				if (t == label || SUB_LABEL.matcher(t.text()).matches()) continue;
				if (b.top() > desc.bottom() + 5 || b.bottom() <= desc.top()) continue;
				// 사이에 가로선이 있으면 다음 하위표가 시작된 것
				Box current = desc;
				if (available.stream().anyMatch(r -> r.top() >= current.bottom() && r.bottom() <= b.top()
					&& r.horizontalOverlap(current) > 0)) continue;
				desc = desc.union(b);
				description.append(' ').append(t.text());
			}
			panels.add(new SubTableRegion(id, data, desc, description.toString()));
		}

		// 묶음 전체 검증
		Box merged = panels.stream()
			.map(p -> p.dataRegion().union(p.descriptionRegion()))
			.reduce(Box::union)
			.orElseThrow();
		if (scene.cap.top() - merged.bottom() > SEED_GAP || merged.top() < scene.ceiling) {
			return compositeReject(caption, "GROUP_BOUNDARY_" + merged);
		}
		for (int i = 0; i < panels.size(); i++) {
			for (int j = i + 1; j < panels.size(); j++) {
				if (panels.get(i).dataRegion().intersects(panels.get(j).dataRegion())) {
					return compositeReject(caption, "OVERLAPPING_PANELS");
				}
			}
		}
		if (scene.otherCaptions.stream().anyMatch(merged::intersects)) return compositeReject(caption, "OTHER_CAPTION");
		for (Box b : scene.lines) {
			if (!merged.intersects(b)) continue;
			if (panels.stream().noneMatch(p -> p.dataRegion().union(p.descriptionRegion()).contains(b))) {
				return compositeReject(caption, "UNOWNED_TEXT_" + b);
			}
		}

		Box result = new Box(
			Math.max(0, merged.x0() - PADDING),
			Math.max(scene.ceiling, merged.top() - PADDING),
			Math.min(page.width(), merged.x1() + PADDING),
			Math.min(scene.cap.top(), merged.bottom() + PADDING));
		log.debug("[TABLE-COMPOSITE-RESULT] caption={} panels={} region={}", caption.name(), panels.size(), result);
		return Optional.of(new CompositeRegion(result, panels));
	}

	/**
	 * PDFBox가 여러 칸을 한 줄(TextLine)로 합쳐 내는 행이 이어지는지
	 * - 끝에 붙은 숫자 개수가 같고, 오른쪽 끝이 맞고, 바로 아래로 이어지는 두 행이 있으면 참
	 * - 라벨과 가로선으로 이미 하위표임이 확인된 범위 안에서만 쓴다.
	 */
	static boolean hasMergedNumericRows(PageLayout page, List<List<Box>> rows, Box core) {
		Box previous = null;
		int previousCount = 0;
		for (List<Box> row : rows) {
			if (row.size() != 1) {
				previous = null;
				continue;
			}
			Box b = row.getFirst();
			TextLine line = page.lines().stream().filter(t -> t.box().equals(b)).findFirst().orElse(null);
			if (line == null || b.width() < core.width() * 0.5f
				|| b.x0() < core.x0() - PADDING || b.x1() > core.x1() + PADDING) {
				previous = null;
				continue;
			}
			Matcher m = NUMERIC_TAIL.matcher(line.text());
			if (!m.find()) {
				previous = null;
				continue;
			}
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

	/**
	 * 대체 2: 실제로 그려진 사각형 테두리가 같은 모양으로 3개 이상 쌓인 표
	 * - 사각형마다 열이 맞는 행이 두 개 이상 있어야 한다.
	 * - 찾은 묶음에서 위아래로 열이 맞는 행을 더 붙인다.
	 * - 다른 표 캡션이 더 가까우면 그 표의 것으로 보고 포기한다.
	 */
	private static Optional<Box> recoverRepeatedRectangles(PageLayout page, Caption caption, CaptionScene scene) {
		List<Box> rects = page.graphics().stream()
			.flatMap(g -> g.strokedRectangles().stream())
			.map(scene::toPage)
			.distinct()
			.filter(b -> b.width() >= MIN_RULE_WIDTH && b.height() >= 8
				&& b.top() >= scene.ceiling && b.bottom() <= scene.cap.top()
				&& b.horizontalOverlap(scene.cap) > 0
				&& b.x0() >= scene.column()[0] && b.x1() <= scene.column()[1])
			.sorted(Comparator.comparingDouble(Box::bottom).reversed())
			.toList();

		for (Box seed : rects) {
			if (scene.cap.top() - seed.bottom() > FALLBACK_SEED_GAP) continue;

			// 시작 사각형과 양 끝·높이가 같은 사각형을 위로 모은다.
			List<Box> cluster = new ArrayList<>();
			cluster.add(seed);
			Box last = seed;
			for (Box b : rects) {
				if (b.bottom() > last.top() + 0.5f) continue;
				if (last.top() - b.bottom() > 2 * ROW_GAP) break;
				if (Math.abs(b.x0() - seed.x0()) > RULE_EDGE_TOLERANCE
					|| Math.abs(b.x1() - seed.x1()) > RULE_EDGE_TOLERANCE
					|| Math.abs(b.height() - seed.height()) > Math.max(3, seed.height() * 0.2f)) continue;
				cluster.add(b);
				last = b;
			}
			if (cluster.size() < 3) continue;

			Box core = cluster.stream().reduce(Box::union).orElseThrow();
			float left = Math.max(scene.column()[0], core.x0() - ROW_GAP);
			float right = Math.min(scene.column()[1], core.x1() + PADDING);
			Box envelope = new Box(
				left,
				Math.max(scene.ceiling, core.top() - FALLBACK_SEED_GAP),
				right,
				Math.min(scene.cap.top(), core.bottom() + FALLBACK_SEED_GAP));
			float bodyWidth = bodyLineWidth(scene);
			List<List<Box>> rows = groupRows(scene.lines.stream()
				.filter(b -> b.horizontalOverlap(core) > 0 || (b.x0() >= left && b.x1() <= core.x0()))
				.filter(b -> b.bottom() >= envelope.top() && b.top() <= envelope.bottom())
				.toList());

			// 사각형 안의 행: 칸이 둘 이상이고 본문 줄이 아니어야 한다.
			List<List<Box>> anchors = rows.stream()
				.filter(r -> rowBox(r).bottom() >= core.top() && rowBox(r).top() <= core.bottom()
					&& r.size() >= 2 && safeRow(r, envelope, bodyWidth))
				.toList();
			if (anchors.size() < 3) continue;
			boolean unsafeInside = rows.stream()
				.filter(r -> {
					Box b = rowBox(r);
					return b.top() >= core.top() && b.bottom() <= core.bottom();
				})
				.anyMatch(r -> !safeRow(r, envelope, bodyWidth));
			if (unsafeInside) continue;

			// 사각형마다 다른 행과 열이 맞는 행이 두 개 이상
			boolean supported = cluster.stream().allMatch(b -> anchors.stream()
				.filter(r -> {
					Box rb = rowBox(r);
					float middle = (rb.top() + rb.bottom()) / 2;
					return middle >= b.top() - 2 && middle <= b.bottom() + 2;
				})
				.filter(r -> anchors.stream().anyMatch(a -> a != r && alignedCells(r, a) >= 2))
				.count() >= 2);
			if (!supported) continue;

			// 캡션 쪽과 반대쪽으로 열이 맞는 행을 더 붙인다. (칸 하나짜리 행은 연속 3개까지)
			float top = core.top();
			float bottom = core.bottom();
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
				if (towardCaption) bottom = cursor;
				else top = cursor;
			}

			Box result = new Box(left, Math.max(scene.ceiling, top - PADDING), right,
				Math.min(scene.cap.top(), bottom + PADDING));
			if (scene.otherCaptions.stream().anyMatch(result::intersects)) continue;
			boolean closerCaption = page.captions().stream()
				.filter(c -> !c.equals(caption) && c.kind() == CaptionKind.TABLE)
				.anyMatch(c -> scene.toPage(c.box()).horizontalOverlap(core) > 0
					&& scene.toPage(c.box()).distanceTo(core) < scene.cap.distanceTo(core));
			if (closerCaption) continue;

			Box actual = scene.toPage(result);
			log.debug("[TABLE-RECTANGLE-RESULT] caption={} side={} rectangles={} region={}",
				caption.name(), side(scene), cluster.size(), actual);
			return Optional.of(actual);
		}
		return Optional.empty();
	}

	/**
	 * 반대쪽에서 찾은 시작 가로선이 다른 표 캡션의 주된 쪽 시작 가로선과 같은 선이면 그 표의 것
	 * - 표 사이에 낀 캡션이 이웃 표를 가져가지 않도록 한다.
	 */
	private static boolean claimedOnPreferredSide(PageLayout page, Caption caption, Side preferred,
		CaptionScene scene, Box seed) {
		if (side(scene) == preferred) return false;
		Box actual = scene.toPage(seed);
		for (Caption other : page.captions()) {
			if (other.equals(caption) || other.kind() != CaptionKind.TABLE) continue;
			if (actual.horizontalOverlap(other.box()) <= 0) continue;
			CaptionScene rival = preferred == Side.ABOVE ? CaptionScene.above(page, other) : CaptionScene.below(page, other);
			Box rivalSeed = seedRule(rival);
			// 겹치는 영역이 아니라 같은 가로선인지 비교한다.
			if (rivalSeed != null && actual.distanceTo(rival.toPage(rivalSeed)) < 0.01f
				&& Math.abs(actual.x0() - rivalSeed.x0()) < 0.01f
				&& Math.abs(actual.x1() - rivalSeed.x1()) < 0.01f
				&& Math.abs(actual.top() - rival.toPage(rivalSeed).top()) < 0.01f) {
				log.debug("[TABLE-OWNERSHIP-REJECT] caption={} rival={} side={}", caption.name(), other.name(), side(scene));
				return true;
			}
		}
		return false;
	}

	/**
	 * 가로선이 하나뿐인 표 (머리글 아래 구분선만 있는 표)
	 * - 가로선 하나만으로는 표로 보지 않는다. 가로선과 캡션 사이에 열이 맞는 행이 두 줄 이상 이어져야 한다.
	 * - 가로 범위는 기존 영역을 그대로 둔다.
	 */
	private static Box recoverSingleRuleRows(CaptionScene scene, Box seed, Box pageRegion) {
		Box base = scene.toPage(pageRegion);
		long ruleCount = rules(scene).stream().filter(base::contains).count();
		if (ruleCount != 1) return pageRegion;

		float limit = Math.min(scene.cap.top(), seed.bottom() + FALLBACK_SEED_GAP);
		float bodyWidth = bodyLineWidth(scene);
		List<List<Box>> rows = groupRows(scene.lines.stream()
			.filter(b -> b.top() >= seed.bottom() && b.bottom() <= limit && b.horizontalOverlap(base) > 0)
			.toList());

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

		// 여백이 다음 줄을 침범하지 않도록
		float end = Math.min(limit, cursor + PADDING);
		for (List<Box> row : rows) {
			Box bounds = rowBox(row);
			if (bounds.top() >= cursor && bounds.bottom() > cursor) end = Math.min(end, bounds.top());
		}
		Box result = scene.toPage(new Box(base.x0(), base.top(), base.x1(), Math.max(cursor, end)));
		log.debug("[TABLE-SINGLE-RULE-RESULT] side={} rows={} before={} after={}", side(scene), count, pageRegion, result);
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

	/** 캡션 위 maxGap 안에서 캡션과 가로로 겹치면서 가장 가까운 가로선 */
	private static Box seedRule(CaptionScene scene, float maxGap) {
		Box seed = null;
		for (Box r : rules(scene)) {
			float gap = scene.cap.top() - r.bottom();
			if (gap > maxGap || r.horizontalOverlap(scene.cap) <= 0) continue;
			if (seed == null || r.bottom() > seed.bottom()) seed = r;
		}
		return seed;
	}

	/** 시작 가로선에서 위로 가로선을 이어 붙인 영역 */
	private static Box chain(CaptionScene scene, Box seed, PageLayout page, Caption caption, BodyLinePositions body) {
		List<Box> rules = rules(scene);
		float bodyWidth = bodyLineWidth(scene);
		Box region = seed;
		Box last = seed;

		while (true) {
			Box next = null;
			for (Box r : rules) {
				if (r.bottom() >= last.top() - 1) continue;
				if (r.horizontalOverlap(last) < Math.min(r.width(), last.width()) * RULE_OVERLAP_RATIO) continue;
				// 표의 가로선은 표 폭의 절반 이상 (그림 축 같은 짧은 선으로 넘어가지 않도록. 짧은 부분 괘선은 건너뜀)
				if (r.width() < region.width() * RULE_OVERLAP_RATIO) continue;
				if (next == null || r.bottom() > next.bottom()) next = r;
			}
			if (next == null || hasBodyLineBetween(scene, next, last, bodyWidth, body)) break;
			region = region.union(next);
			last = next;
		}

		// 글자를 붙이기 전에 옆 표와의 경계를 정한다. (글자 줄이 나란한 두 표를 잇지 않도록)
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

	/**
	 * 나란히 놓인 옆 표와의 좌우 경계 {왼쪽, 오른쪽}
	 * - 옆에 다른 표 캡션이 있고, 그 쪽에 같은 폭의 가로선이 반복될 때만 경계를 둔다.
	 * - 경계는 가로선 영역 끝에 두므로 가로선 영역 자체는 잘리지 않는다.
	 */
	private static float[] lateralFence(CaptionScene scene, PageLayout page, Caption caption, Box own) {
		float left = 0;
		float right = scene.width;
		if (own.height() <= 1) return new float[] {left, right};

		for (Caption other : page.captions()) {
			if (other.equals(caption) || other.kind() != CaptionKind.TABLE) continue;
			Box c = scene.toPage(other.box());
			boolean onRight = c.x0() >= scene.cap.x1();
			boolean onLeft = c.x1() <= scene.cap.x0();
			if (!onRight && !onLeft) continue;
			float dy = Math.max(0, Math.max(own.top() - c.bottom(), c.top() - own.bottom()));
			if (dy > FALLBACK_SEED_GAP) continue;

			// 단 안의 가로선만이 아니라 페이지의 모든 가로선에서 옆 표의 가로선을 찾는다.
			List<Box> rivals = scene.graphics.stream()
				.filter(g -> g.kind() == GraphicKind.LINE)
				.map(Graphic::box)
				.filter(r -> r.height() <= 2 && r.width() >= MIN_RULE_WIDTH
					&& r.top() >= own.top() - RULE_EDGE_TOLERANCE && r.bottom() <= own.bottom() + RULE_EDGE_TOLERANCE
					&& r.horizontalOverlap(c) >= Math.min(r.width(), c.width()) * RULE_OVERLAP_RATIO
					&& r.horizontalOverlap(own) <= RULE_EDGE_TOLERANCE
					&& (onRight ? Math.abs(r.x0() - own.x1()) <= ADJACENT_RULE_GAP
						: Math.abs(r.x1() - own.x0()) <= ADJACENT_RULE_GAP))
				.toList();
			boolean repeated = rivals.stream().anyMatch(a -> rivals.stream().anyMatch(b ->
				Math.abs(a.top() - b.top()) > 1
					&& Math.abs(a.x0() - b.x0()) <= RULE_EDGE_TOLERANCE
					&& Math.abs(a.x1() - b.x1()) <= RULE_EDGE_TOLERANCE));
			if (!repeated) continue;

			if (onRight) right = Math.min(right, own.x1());
			else left = Math.max(left, own.x0());
			log.debug("[TABLE-LATERAL-FENCE] caption={} rival={} left={} right={}", caption.name(), other.name(), left, right);
		}
		return new float[] {left, right};
	}

	/**
	 * 가로선 영역에서 캡션 쪽으로, 열이 맞는 데이터 행을 이어서 더 붙인다.
	 * - 기존 영역은 그대로 두고 아래쪽 끝만 늘린다. (아래쪽 탐색은 뒤집힌 좌표에서 같은 처리)
	 * - 칸 하나짜리 그룹 제목 줄은 다음 데이터 행이 확인될 때만 포함한다.
	 * - 마지막 데이터 행 바로 아래의 닫는 가로선까지 포함한다.
	 */
	private static Box expandTowardCaption(CaptionScene scene, Box pageRegion) {
		Box base = scene.toPage(pageRegion);   // 뒤집기는 역변환도 같음
		float limit = Math.min(scene.cap.top(), base.bottom() + MAX_ROW_EXTENSION);
		if (limit <= base.bottom()) return pageRegion;

		float bodyWidth = bodyLineWidth(scene);
		List<List<Box>> rows = groupRows(scene.lines.stream()
			.filter(b -> b.top() >= base.top() && b.bottom() <= limit && b.horizontalOverlap(base) > 0)
			.toList());
		List<List<Box>> anchors = rows.stream()
			.filter(row -> rowBox(row).bottom() <= base.bottom() && row.size() >= 2 && safeRow(row, base, bodyWidth))
			.toList();
		if (anchors.isEmpty()) return pageRegion;

		float bottom = base.bottom();
		float cursor = bottom;
		boolean pendingHeading = false;
		for (List<Box> row : rows) {
			Box bounds = rowBox(row);
			if (bounds.bottom() <= base.bottom()) continue;
			if (bounds.top() - cursor > ROW_GAP || !safeRow(row, base, bodyWidth)
				|| scene.otherCaptions.stream().anyMatch(c -> c.intersects(
					new Box(base.x0(), base.bottom(), base.x1(), bounds.bottom())))) break;

			if (row.size() >= 2 && anchors.stream().anyMatch(a -> alignedCells(row, a) >= 2)) {
				bottom = bounds.bottom();
				cursor = bottom;
				pendingHeading = false;
			} else if (!pendingHeading && row.size() == 1 && bounds.width() < base.width() * 0.5f
				&& anchors.stream().anyMatch(a -> alignedCells(row, a) >= 1)) {
				pendingHeading = true;
				cursor = bounds.bottom();
			} else {
				break;
			}
		}
		if (bottom <= base.bottom()) return pageRegion;

		float edge = bottom;
		for (Box rule : rules(scene)) {
			if (rule.top() >= bottom && rule.bottom() <= Math.min(limit, bottom + HEADER_GAP)
				&& rule.horizontalOverlap(base) >= base.width() * 0.7f) edge = Math.max(edge, rule.bottom());
		}
		// 여백이 다른 캡션이나 붙이지 않은 다음 줄을 침범하지 않도록
		float end = Math.min(limit, edge + PADDING);
		for (Box c : scene.otherCaptions) {
			if (c.top() >= bottom && c.horizontalOverlap(base) > 0) end = Math.min(end, c.top());
		}
		for (List<Box> row : rows) {
			Box b = rowBox(row);
			if (b.top() >= bottom && b.bottom() > bottom) end = Math.min(end, b.top());
		}
		Box result = scene.toPage(new Box(base.x0(), base.top(), base.x1(), Math.max(bottom, end)));
		log.debug("[TABLE-ROW-EXPANSION] side={} before={} after={}", side(scene), pageRegion, result);
		return result;
	}

	/** 위에서부터 높이가 비슷한 상자끼리 한 행으로 묶는다. */
	private static List<List<Box>> groupRows(List<Box> boxes) {
		List<List<Box>> rows = new ArrayList<>();
		for (Box b : boxes.stream().sorted(Comparator.comparingDouble(Box::top)).toList()) {
			if (rows.isEmpty() || b.top() - rows.getLast().getFirst().top() > ROW_Y_TOLERANCE) {
				rows.add(new ArrayList<>());
			}
			rows.getLast().add(b);
		}
		return rows;
	}

	private static Box rowBox(List<Box> row) {
		return row.stream().reduce(Box::union).orElseThrow();
	}

	/** 행의 모든 칸이 영역 안에 있고 본문 줄 너비가 아닌지 */
	private static boolean safeRow(List<Box> row, Box base, float bodyWidth) {
		return row.stream().allMatch(b -> b.x0() >= base.x0() && b.x1() <= base.x1()
			&& b.width() < bodyWidth - BODY_WIDTH_TOLERANCE);
	}

	/** 기준 행과 왼쪽 또는 오른쪽 끝이 맞는 칸 수 (기준 칸 하나는 한 번만 짝지음) */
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
			if (g.kind() != GraphicKind.LINE || b.height() > 2 || b.width() < MIN_RULE_WIDTH) continue;
			if (b.bottom() > scene.cap.top() || b.top() < scene.ceiling) continue;
			float inColumn = Math.max(0, Math.min(b.x1(), column[1]) - Math.max(b.x0(), column[0]));
			if (inColumn < b.width() * 0.5f) continue;
			rules.add(b);
		}
		return rules;
	}

	/**
	 * 두 가로선 사이에 본문 줄이 있는지
	 * - 문서의 본문 위치를 알면 양 끝이 본문 위치와 맞는 줄만 본문으로 본다.
	 *   (여러 칸이 한 줄로 합쳐진 표 머리글은 본문보다 넓어도 본문이 아님)
	 * - 모르면 페이지 단위 본문 줄 너비 이상인 줄을 본문으로 본다.
	 */
	private static boolean hasBodyLineBetween(CaptionScene scene, Box upper, Box lower, float bodyWidth,
		BodyLinePositions body) {
		for (Box b : scene.lines) {
			if (b.top() < upper.bottom() || b.bottom() > lower.top() || b.horizontalOverlap(lower) <= 0) continue;
			boolean bodyLine = body.known() ? body.matches(b) : b.width() >= bodyWidth - BODY_WIDTH_TOLERANCE;
			if (bodyLine) return true;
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

	private static Side side(CaptionScene scene) {
		return scene.isBelow() ? Side.BELOW : Side.ABOVE;
	}
}
