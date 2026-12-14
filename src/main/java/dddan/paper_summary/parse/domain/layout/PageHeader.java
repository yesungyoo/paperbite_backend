package dddan.paper_summary.parse.domain.layout;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * 페이지 머리말 경계
 * - 절반 이상의 페이지 위쪽 같은 높이에 페이지 너비 절반 이상의 가로선이 반복되고,
 *   그 바로 위에 머리말 글자가 있으면 머리말 아래 구분선으로 본다. (학회 양식의 "논문 제목 ― 쪽 번호" 머리말)
 * - 글자가 위에 없는 가로선은 페이지 맨 위에서 시작하는 글 상자 그림의 테두리일 수 있어 머리말로 보지 않는다.
 * - 그 가로선 아래부터를 본문 영역으로 본다. 구분선이 없는 머리말은 찾지 않는다.
 */
public final class PageHeader {

	/** 페이지 높이 대비 이 비율 안쪽 위만 머리말로 봄 */
	static final float TOP_BAND_RATIO = 0.12f;
	/** 같은 높이로 보는 오차 (pt) */
	static final float SAME_Y = 1.5f;
	/** 머리말로 볼 최소 반복 페이지 수 */
	static final int MIN_PAGES = 3;
	/** 머리말로 볼 최소 반복 비율 (전체 페이지 대비) */
	static final float MIN_PAGE_RATIO = 0.5f;
	/** 머리말 글자와 구분선 사이 최대 간격 (pt) */
	static final float TEXT_GAP = 12f;

	private PageHeader() {
	}

	/** 페이지별 본문 시작 높이 (머리말 구분선 바로 아래). 머리말이 없는 페이지는 빠짐 */
	public static Map<Integer, Float> contentTops(DocumentLayout layout) {
		List<float[]> rules = new ArrayList<>();   // {페이지, 위, 아래}
		for (PageLayout page : layout.pages()) {
			for (Graphic g : page.graphics()) {
				Box b = g.box();
				if (g.kind() == GraphicKind.LINE && b.height() <= 2 && b.width() >= page.width() * 0.5f
					&& b.top() <= page.height() * TOP_BAND_RATIO && hasTextAbove(page, b)) {
					rules.add(new float[] {page.pageNumber(), b.top(), b.bottom()});
				}
			}
		}

		Map<Integer, Float> tops = new HashMap<>();
		for (float[] rule : rules) {
			long pages = rules.stream()
				.filter(r -> Math.abs(r[1] - rule[1]) <= SAME_Y)
				.map(r -> r[0])
				.distinct()
				.count();
			if (pages < MIN_PAGES || pages < layout.pages().size() * MIN_PAGE_RATIO) continue;
			tops.merge((int) rule[0], rule[2] + 0.5f, Math::max);
		}
		return tops;
	}

	/** 가로선 바로 위에 가로선과 겹치는 글자 줄이 있는지 (머리말 글자) */
	private static boolean hasTextAbove(PageLayout page, Box rule) {
		return page.lines().stream().map(TextLine::box)
			.anyMatch(b -> b.bottom() <= rule.top() + 1 && rule.top() - b.bottom() <= TEXT_GAP && b.horizontalOverlap(rule) > 0);
	}
}
