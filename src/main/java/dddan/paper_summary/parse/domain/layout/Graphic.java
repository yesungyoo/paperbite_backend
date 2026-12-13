package dddan.paper_summary.parse.domain.layout;

/**
 * 페이지에 실제로 그려진 그래픽 객체 하나의 영역
 */
public record Graphic(int pageNumber, GraphicKind kind, Box box) {
}
