package dddan.paper_summary.parse.domain.layout;

/**
 * 한 줄의 텍스트와 그 영역
 */
public record TextLine(int pageNumber, String text, Box box) {
}
