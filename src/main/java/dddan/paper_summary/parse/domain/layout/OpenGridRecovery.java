package dddan.paper_summary.parse.domain.layout;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;

/**
 * 닫는 가로선이 없는 표를 위한 보수적인 마지막 대체 경로.
 * 캡션 가까이에서 끝나는 두 개 이상의 내부 세로 구분선, 이들을 가로지르는
 * 머리글 구분선, 여러 데이터 행을 모두 확인한다. 기존 탐색 성공 결과에는 적용하지 않는다.
 */
final class OpenGridRecovery {
	private OpenGridRecovery() {}

	private record Track(float x, float top, float bottom) {}

	static Optional<Box> find(CaptionScene scene) {
		List<Track> tracks = tracks(scene);
		List<Box> candidates = new ArrayList<>();
		for (Graphic graphic : scene.graphics) {
			Box rule = graphic.box();
			if (graphic.kind() != GraphicKind.LINE || !finite(rule) || rule.height() < 0 || rule.height() > 2f
				|| rule.width() < TableRegionFinder.MIN_RULE_WIDTH || rule.top() < scene.ceiling
				|| rule.bottom() >= scene.cap.top() || rule.horizontalOverlap(scene.cap) <= 0) continue;
			float[] column = scene.column();
			if (rule.x0() < column[0] - TableRegionFinder.PADDING || rule.x1() > column[1] + TableRegionFinder.PADDING) continue;
			List<Track> internal = tracks.stream().filter(t ->
				t.x() > rule.x0() + TableRegionFinder.PADDING && t.x() < rule.x1() - TableRegionFinder.PADDING
				&& t.top() <= rule.top() && t.bottom() >= rule.bottom()
				&& rule.top() - t.top() <= TableRegionFinder.ROW_GAP
				&& t.bottom() - rule.bottom() >= TableRegionFinder.MIN_RULE_WIDTH
				&& scene.cap.top() - t.bottom() <= TableRegionFinder.SEED_GAP).toList();
			for (Track anchor : internal) {
				List<Track> aligned = internal.stream().filter(t ->
					Math.abs(t.top() - anchor.top()) <= TableRegionFinder.RULE_EDGE_TOLERANCE
					&& Math.abs(t.bottom() - anchor.bottom()) <= TableRegionFinder.RULE_EDGE_TOLERANCE).toList();
				if (aligned.size() < 2) continue;
				float left = Math.max(column[0], rule.x0() - TableRegionFinder.PADDING);
				float right = Math.min(column[1], rule.x1() + TableRegionFinder.PADDING);
				float top = Math.max(scene.ceiling, (float) aligned.stream().mapToDouble(Track::top).min().orElseThrow() - TableRegionFinder.PADDING);
				float bottom = Math.min(scene.cap.top(), (float) aligned.stream().mapToDouble(Track::bottom).max().orElseThrow() + TableRegionFinder.PADDING);
				Box candidate = new Box(left, top, right, bottom);
				if (!valid(candidate) || !hasGridRows(scene, candidate, rule, aligned)) continue;
				if (scene.otherCaptions.stream().anyMatch(candidate::intersects)
					|| scene.graphics.stream().anyMatch(g -> g.kind() == GraphicKind.IMAGE && candidate.intersects(g.box()))) continue;
				if (candidates.stream().noneMatch(candidate::equals)) candidates.add(candidate);
			}
		}
		// 서로 다른 후보가 나오면 소유권이 불명확하므로 복구하지 않는다.
		return candidates.size() == 1 ? Optional.of(scene.toPage(candidates.getFirst())) : Optional.empty();
	}

	private static boolean hasGridRows(CaptionScene scene, Box candidate, Box rule, List<Track> tracks) {
		float first = (float) tracks.stream().mapToDouble(Track::x).min().orElseThrow();
		float last = (float) tracks.stream().mapToDouble(Track::x).max().orElseThrow();
		List<Box> cells = new ArrayList<>();
		for (Box b : scene.lines) {
			if (!valid(b) || !b.intersects(candidate)) continue;
			if (!candidate.contains(b)) return false;
			cells.add(b);
		}
		cells.sort(Comparator.comparingDouble(Box::top));
		List<List<Box>> rows = new ArrayList<>();
		for (Box b : cells) {
			if (rows.isEmpty() || b.top() - rows.getLast().getFirst().top() > TableRegionFinder.ROW_Y_TOLERANCE) rows.add(new ArrayList<>());
			rows.getLast().add(b);
		}
		boolean header = false;
		int dataRows = 0;
		boolean separated = false;
		float previousBottom = rule.bottom();
		for (List<Box> row : rows) {
			Box bounds = row.stream().reduce(Box::union).orElseThrow();
			float center = (bounds.top() + bounds.bottom()) / 2f;
			float ruleY = (rule.top() + rule.bottom()) / 2f;
			// 글꼴의 높이 상자가 괘선을 아주 조금 가로지를 수 있다. 중심으로 행 쪽을 정하되,
			// 글자가 괘선 양쪽으로 크게 걸쳐 있으면 모호한 후보로 본다.
			if ((center < ruleY && bounds.bottom() - ruleY > TableRegionFinder.RULE_EDGE_TOLERANCE)
				|| (center >= ruleY && ruleY - bounds.top() > TableRegionFinder.RULE_EDGE_TOLERANCE)) return false;
			// 머리글/행이 두 내부 구분선의 양쪽까지 실제로 분포해야 한다.
			if (bounds.x0() >= first || bounds.x1() <= last) return false;
			if (center < ruleY) {
				header = true;
				separated |= row.size() >= 2;
			} else {
				if (bounds.top() - previousBottom > TableRegionFinder.ROW_GAP) return false;
				dataRows++;
				separated |= row.size() >= 2;
				previousBottom = bounds.bottom();
			}
		}
		if (!header || dataRows < 2 || !separated || candidate.bottom() - previousBottom > TableRegionFinder.ROW_GAP) return false;
		// 캡션 전까지 남은 글자가 있다면 데이터 행을 놓쳤거나 다른 내용을 포함할 위험이 있다.
		return scene.lines.stream().noneMatch(b -> valid(b) && b.top() >= candidate.bottom()
			&& b.bottom() <= scene.cap.top() && b.horizontalOverlap(candidate) > 0);
	}

	/** 같은 x에서 행 단위로 그려진 세로선만 연결한다. 빈 공간을 건너뛰지 않는다. */
	private static List<Track> tracks(CaptionScene scene) {
		List<Track> segments = scene.graphics.stream().filter(g -> g.kind() == GraphicKind.LINE).map(Graphic::box)
			.filter(b -> finite(b) && b.width() >= 0 && b.width() <= TableRegionFinder.RULE_EDGE_TOLERANCE
				&& b.height() > b.width() && b.top() >= scene.ceiling && b.bottom() <= scene.cap.top())
			.map(b -> new Track((b.x0() + b.x1()) / 2f, b.top(), b.bottom()))
			.sorted(Comparator.comparingDouble(Track::x).thenComparingDouble(Track::top)).toList();
		List<Track> result = new ArrayList<>();
		for (int i = 0; i < segments.size();) {
			float x = segments.get(i).x();
			int j = i + 1;
			while (j < segments.size() && segments.get(j).x() - x <= TableRegionFinder.RULE_EDGE_TOLERANCE) j++;
			List<Track> sameX = segments.subList(i, j).stream().sorted(Comparator.comparingDouble(Track::top)).toList();
			Track current = sameX.getFirst();
			for (Track next : sameX.subList(1, sameX.size())) {
				if (next.top() <= current.bottom() + TableRegionFinder.RULE_EDGE_TOLERANCE) {
					current = new Track(x, current.top(), Math.max(current.bottom(), next.bottom()));
				} else {
					result.add(current);
					current = new Track(x, next.top(), next.bottom());
				}
			}
			result.add(current);
			i = j;
		}
		return result;
	}

	private static boolean finite(Box b) {
		return Float.isFinite(b.x0()) && Float.isFinite(b.top()) && Float.isFinite(b.x1()) && Float.isFinite(b.bottom());
	}

	private static boolean valid(Box b) { return finite(b) && b.width() > 0 && b.height() > 0; }
}
