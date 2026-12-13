package dddan.paper_summary.parse.domain.layout;

/**
 * 페이지 안의 사각형 영역 (PDF 포인트 단위, 페이지 왼쪽 위가 원점, 아래로 갈수록 y 증가)
 */
public record Box(float x0, float top, float x1, float bottom) {

	public float width() {
		return x1 - x0;
	}

	public float height() {
		return bottom - top;
	}

	public float area() {
		return Math.max(0, width()) * Math.max(0, height());
	}

	/** 두 영역을 모두 포함하는 가장 작은 영역 */
	public Box union(Box other) {
		return new Box(
			Math.min(x0, other.x0), Math.min(top, other.top),
			Math.max(x1, other.x1), Math.max(bottom, other.bottom));
	}

	public boolean intersects(Box other) {
		return x0 < other.x1 && other.x0 < x1 && top < other.bottom && other.top < bottom;
	}

	/** 가로 방향으로 겹치는 길이 */
	public float horizontalOverlap(Box other) {
		return Math.max(0, Math.min(x1, other.x1) - Math.max(x0, other.x0));
	}
}
