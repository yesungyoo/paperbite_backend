package dddan.paper_summary.parse.domain.layout;

import java.util.List;

/**
 * 페이지에 실제로 그려진 그래픽 객체 하나의 영역
 * - strokedRectangles: 이 그래픽 안에서 선으로 그린(stroke) 축 정렬 사각형들
 *   (사각형 테두리로 된 표를 찾는 데만 쓴다. 채우기만 한 사각형은 넣지 않는다)
 */
public record Graphic(int pageNumber, GraphicKind kind, Box box, List<Box> strokedRectangles) {

	public Graphic {
		strokedRectangles = List.copyOf(strokedRectangles);
	}

	public Graphic(int pageNumber, GraphicKind kind, Box box) {
		this(pageNumber, kind, box, List.of());
	}
}
