package dddan.paper_summary.parse.domain.layout;

import java.util.List;
import java.util.Optional;

/**
 * 문서 전체의 레이아웃
 * - bodyEnd: 본문이 끝나는 위치 (참고문헌 제목 줄). 없으면 문서 끝까지 본문이다.
 *   섹션 분리와 같은 끝 지점이며, 표·그림도 이 위치 전까지만 본문으로 본다.
 */
public record DocumentLayout(List<PageLayout> pages, Optional<Position> bodyEnd) {

	/** 페이지 안의 위치 */
	public record Position(int pageNumber, float y) {
	}

	public static DocumentLayout empty() {
		return new DocumentLayout(List.of(), Optional.empty());
	}

	/** (page, y)가 본문 범위 안인지 */
	public boolean isInBody(int pageNumber, float y) {
		if (bodyEnd.isEmpty()) return true;
		Position end = bodyEnd.get();
		return pageNumber < end.pageNumber() || (pageNumber == end.pageNumber() && y < end.y());
	}

	/** 본문 범위 안의 캡션 (문서 순서) */
	public List<Caption> bodyCaptions() {
		return pages.stream()
			.flatMap(p -> p.captions().stream())
			.filter(c -> isInBody(c.pageNumber(), c.box().top()))
			.toList();
	}

	public long bodyCaptionCount(CaptionKind kind) {
		return bodyCaptions().stream().filter(c -> c.kind() == kind).count();
	}
}
