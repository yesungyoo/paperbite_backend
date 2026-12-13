package dddan.paper_summary.parse.domain.layout;

import java.util.List;

/**
 * 한 페이지의 레이아웃 (텍스트 줄, 캡션, 그래픽 객체)
 */
public record PageLayout(
	int pageNumber,
	float width,
	float height,
	List<TextLine> lines,
	List<Caption> captions,
	List<Graphic> graphics
) {
}
