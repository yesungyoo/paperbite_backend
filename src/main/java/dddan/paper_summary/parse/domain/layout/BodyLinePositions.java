package dddan.paper_summary.parse.domain.layout;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/**
 * 문서의 본문 줄 위치 (왼쪽 끝, 오른쪽 끝)
 * - 양쪽 정렬된 본문 줄은 단마다 왼쪽·오른쪽 끝이 같다. 문서 전체 줄의 양 끝을 모아 자주 나오는 위치를 본문 위치로 본다.
 *   1단 논문은 위치 하나, 2단 논문은 왼쪽 단·오른쪽 단 두 개가 나온다. 부록만 1단인 논문처럼 섞인 형식은 여러 개가 나온다.
 * - 페이지 하나가 아니라 문서 전체로 세므로, 표만 있는 페이지에서도 본문 위치가 흔들리지 않는다.
 * - 여러 단이면 본문 영역 전체 폭도 본문 위치로 본다. (두 단에 걸친 각주·문단)
 * - 표 머리글처럼 여러 칸이 한 줄로 합쳐진 줄은 양 끝이 본문 위치와 맞지 않는다.
 */
public final class BodyLinePositions {

	/** 페이지 너비 대비 이 비율보다 짧은 줄은 세지 않음 (표 칸, 수식 등) */
	static final float MIN_LINE_RATIO = 0.25f;
	/** 같은 위치로 묶는 양 끝 오차 (pt) */
	static final float CLUSTER_TOLERANCE = 2.5f;
	/** 본문 위치로 볼 최소 비율 (센 줄 대비). 본문 위치는 25% 이상, 첫 줄 들여쓰기 등은 12% 이하로 나뉜다. */
	static final float MIN_SHARE = 0.15f;
	/** 본문 위치로 볼 최소 줄 수 */
	static final int MIN_LINES = 20;
	/** 본문 위치와 맞는다고 볼 양 끝 오차 (pt) */
	static final float MATCH_TOLERANCE = 4f;

	/** 본문 위치를 모르는 문서 (이전 방식인 페이지 단위 본문 줄 너비를 씀) */
	public static final BodyLinePositions UNKNOWN = new BodyLinePositions(List.of());

	private final List<float[]> positions;   // {왼쪽 끝, 오른쪽 끝}

	private BodyLinePositions(List<float[]> positions) {
		this.positions = List.copyOf(positions);
	}

	public static BodyLinePositions of(DocumentLayout layout) {
		List<Cluster> clusters = new ArrayList<>();
		int counted = 0;
		for (PageLayout page : layout.pages()) {
			for (TextLine line : page.lines()) {
				Box b = line.box();
				if (b.width() < page.width() * MIN_LINE_RATIO) continue;
				counted++;
				Cluster hit = null;
				for (Cluster c : clusters) {
					if (Math.abs(c.x0 - b.x0()) <= CLUSTER_TOLERANCE && Math.abs(c.x1 - b.x1()) <= CLUSTER_TOLERANCE) {
						hit = c;
						break;
					}
				}
				if (hit == null) clusters.add(new Cluster(b.x0(), b.x1()));
				else hit.count++;
			}
		}

		int total = counted;
		List<float[]> positions = new ArrayList<>(clusters.stream()
			.filter(c -> c.count >= MIN_LINES && c.count >= total * MIN_SHARE)
			.sorted(Comparator.comparingDouble(c -> c.x0))
			.map(c -> new float[] {c.x0, c.x1})
			.toList());
		// 여러 단이면 본문 영역 전체 폭(맨 왼쪽 단 왼쪽 끝 ~ 맨 오른쪽 단 오른쪽 끝)도 본문 위치
		// (두 단에 걸친 각주·문단은 어느 한 단과도 맞지 않지만 표 행이 아니다)
		if (positions.size() >= 2) {
			float left = (float) positions.stream().mapToDouble(p -> p[0]).min().orElseThrow();
			float right = (float) positions.stream().mapToDouble(p -> p[1]).max().orElseThrow();
			positions.add(new float[] {left, right});
		}
		return new BodyLinePositions(positions);
	}

	/** 본문 위치를 찾았는지 */
	public boolean known() {
		return !positions.isEmpty();
	}

	/** 줄의 양 끝이 본문 위치 중 하나와 맞는지 */
	public boolean matches(Box b) {
		for (float[] p : positions) {
			if (Math.abs(b.x0() - p[0]) <= MATCH_TOLERANCE && Math.abs(b.x1() - p[1]) <= MATCH_TOLERANCE) return true;
		}
		return false;
	}

	List<float[]> positions() {
		return positions;
	}

	private static final class Cluster {
		final float x0;
		final float x1;
		int count = 1;

		Cluster(float x0, float x1) {
			this.x0 = x0;
			this.x1 = x1;
		}
	}
}
