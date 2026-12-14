package dddan.paper_summary.parse.domain.layout;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/**
 * 이미 찾은 표의 캡션 쪽 경계가 데이터 행을 가르는 경우에만 복구한다.
 * 가로선을 무조건 연장하지 않고, 표 내부의 세로 구분선이 같은 x 위치에서
 * 잘린 행까지 이어지는지 확인한다. 좌우 경계와 반대쪽 경계는 변경하지 않는다.
 * 모든 좌표는 CaptionScene의 정규화된 방향(캡션이 아래) 기준이다.
 */
final class TrailingRowRecovery {

	private TrailingRowRecovery() {}

	static Box extend(CaptionScene scene, Box pageRegion, BodyLinePositions body) {
		Box base = scene.toPage(pageRegion);
		float edge = base.bottom();
		if (!valid(base) || edge >= scene.cap.top()) return pageRegion;

		// 기존 경계를 실제로 가르는 글자가 없는 경우에는 절대로 확장하지 않는다.
		List<Box> crossing = scene.lines.stream()
			.filter(b -> valid(b) && b.top() < edge && b.bottom() > edge && b.horizontalOverlap(base) > 0)
			.toList();
		if (crossing.isEmpty() || crossing.stream().anyMatch(b -> !insideX(b, base))) return pageRegion;
		float crossingTop = (float) crossing.stream().mapToDouble(Box::top).min().orElseThrow();

		// 겹치는 다른 행/본문을 같이 삼키지 않도록 현재 잘린 한 행만 후보로 삼는다.
		List<Box> row = scene.lines.stream().filter(TrailingRowRecovery::valid)
			.filter(b -> b.horizontalOverlap(base) > 0 && Math.abs(b.top() - crossingTop) <= TableRegionFinder.ROW_Y_TOLERANCE)
			.toList();
		if (row.isEmpty() || row.stream().anyMatch(b -> !insideX(b, base) || body.matches(b))) return pageRegion;
		float rowTop = (float) row.stream().mapToDouble(Box::top).min().orElseThrow();
		float rowBottom = (float) row.stream().mapToDouble(Box::bottom).max().orElseThrow();
		if (rowTop < base.top() || rowBottom <= edge || rowBottom >= scene.cap.top()) return pageRegion;
		float rowHeight = rowBottom - rowTop;

		// 현재 행보다 앞선 내부 행까지 세로 구분선이 실제로 연결되어야 한다.
		// 좌표 비교 허용 오차는 기존 표 괘선/행 허용 오차를 재사용한다.
		List<Box> verticals = scene.graphics.stream()
			.filter(g -> g.kind() == GraphicKind.LINE)
			.map(Graphic::box)
			.filter(b -> finite(b) && b.width() >= 0 && b.width() <= TableRegionFinder.RULE_EDGE_TOLERANCE
				&& b.height() > b.width() && b.x0() > base.x0() + TableRegionFinder.PADDING
				&& b.x1() < base.x1() - TableRegionFinder.PADDING
				&& b.top() < scene.cap.top() && b.bottom() > base.top())
			.sorted(Comparator.comparingDouble(Box::x0).thenComparingDouble(Box::top)).toList();
		List<Box> byBottom = verticals.stream().sorted(Comparator.comparingDouble(Box::bottom).reversed()).toList();
		List<Float> supports = new ArrayList<>();
		float terminal = rowBottom;
		for (Box v : verticals) {
			float x = (v.x0() + v.x1()) / 2f;
			if (v.top() > rowTop || v.bottom() < rowBottom || v.bottom() > scene.cap.top()) continue;
			if (supports.stream().anyMatch(s -> Math.abs(s - x) <= TableRegionFinder.RULE_EDGE_TOLERANCE)) continue;
			float coveredFrom = v.top();
			// PDF는 세로 괘선을 행 단위로 따로 그릴 수 있다. 작은 접합 틈만 허용한다.
			for (Box p : byBottom) {
				if (Math.abs((p.x0() + p.x1()) / 2f - x) > TableRegionFinder.RULE_EDGE_TOLERANCE) continue;
				if (p.top() < coveredFrom && p.bottom() >= coveredFrom - TableRegionFinder.RULE_EDGE_TOLERANCE) {
					coveredFrom = p.top();
				}
			}
			if (coveredFrom > Math.max(base.top(), rowTop - rowHeight)) continue;
			supports.add(x);
			terminal = Math.max(terminal, v.bottom());
		}
		// 서로 다른 내부 구분선 두 개 이상. 외곽 테두리나 그림 축 하나만으로 확장하지 않는다.
		if (supports.size() < 2) return pageRegion;
		// 이미 정상적으로 들어간 직전 행도 동일한 열 배치에 걸쳐 있어야 한다.
		float prevTop = rowTop - rowHeight - TableRegionFinder.ROW_GAP;
		List<Box> previous = scene.lines.stream().filter(TrailingRowRecovery::valid)
			.filter(b -> b.top() >= Math.max(base.top(), prevTop) && b.bottom() <= rowTop
				&& insideX(b, base)).toList();
		if (previous.isEmpty()) return pageRegion;
		Box rowBounds = row.stream().reduce(Box::union).orElseThrow();
		// 직전 행의 여러 셀만 합친다. 떨어진 행들을 합쳐 열의 증거로 쓰지 않는다.
		float previousTop = (float) previous.stream().mapToDouble(Box::top).max().orElseThrow();
		Box previousBounds = previous.stream()
			.filter(b -> previousTop - b.top() <= TableRegionFinder.ROW_Y_TOLERANCE)
			.reduce(Box::union).orElseThrow();
		for (float x : supports) {
			if (x <= rowBounds.x0() || x >= rowBounds.x1() || x <= previousBounds.x0() || x >= previousBounds.x1()) return pageRegion;
		}
		// 행 높이보다 큰 추가 확장이나 다른 캡션/텍스트/이미지 침범은 허용하지 않는다.
		if (terminal - edge > rowHeight + TableRegionFinder.PADDING) return pageRegion;
		float end = Math.min(scene.cap.top(), terminal + TableRegionFinder.PADDING);
		for (Box b : scene.lines) {
			if (!valid(b) || b.horizontalOverlap(base) <= 0 || row.contains(b) || b.bottom() <= edge) continue;
			if (b.top() < terminal) return pageRegion;
			end = Math.min(end, b.top());
		}
		Box extension = new Box(base.x0(), edge, base.x1(), end);
		if (!valid(extension) || scene.otherCaptions.stream().anyMatch(extension::intersects)
			|| scene.graphics.stream().anyMatch(g -> g.kind() == GraphicKind.IMAGE && extension.intersects(g.box()))) return pageRegion;
		return scene.toPage(new Box(base.x0(), base.top(), base.x1(), end));
	}

	private static boolean insideX(Box b, Box base) {
		return b.x0() >= base.x0() && b.x1() <= base.x1();
	}

	private static boolean finite(Box b) {
		return Float.isFinite(b.x0()) && Float.isFinite(b.top()) && Float.isFinite(b.x1()) && Float.isFinite(b.bottom());
	}

	private static boolean valid(Box b) {
		return finite(b) && b.width() > 0 && b.height() > 0;
	}
}
