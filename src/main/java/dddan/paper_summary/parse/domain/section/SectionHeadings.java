package dddan.paper_summary.parse.domain.section;

import dddan.paper_summary.parse.domain.layout.DocumentLayout;
import dddan.paper_summary.parse.domain.layout.PageLayout;
import dddan.paper_summary.parse.domain.layout.TextLine;
import dddan.paper_summary.parse.domain.layout.TextStyle;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 글자 모양으로 최상위 섹션 제목 줄을 찾는다.
 * - 후보: 참고문헌 제목이 있는 페이지까지에서 번호로 시작하고, 본문 글자보다 크거나 굵은 줄
 *   (본문 끝 위치는 단을 구분하지 않아, 참고문헌이 오른쪽 단 위에 있으면 같은 페이지 왼쪽 단의 제목이 빠지므로
 *    페이지 단위로만 자른다. 참고문헌 뒤의 제목은 SectionSplitter가 참고문헌에서 멈추므로 쓰이지 않는다)
 * - 그림 속 글자, 번호 목록, 목차도 같은 조건에 걸리므로 글자 모양(크기·굵기)별로 묶고,
 *   번호가 1부터 이어지는 줄이 가장 긴 모양을 섹션 제목 모양으로 고른다.
 *   (길이가 같으면 큰 글자, 1이 다시 나오면 앞의 줄은 목차로 보고 다시 셈)
 * - 이어지는 번호가 2개 미만이면 찾지 못한 것으로 본다. (글자 모양 정보가 없는 경우 포함)
 */
public final class SectionHeadings {

	/** 번호(1~2자리, 뒤에 '.' 가능) + 글자로 시작하는 제목 */
	private static final Pattern NUMBERED = Pattern.compile("^\\s*(\\d{1,2})\\.?\\s+(\\p{L}.*)$");

	/** 본문 글자보다 이만큼(pt) 크면 제목 글자로 봄 */
	private static final float LARGER_BY = 0.8f;

	/** 같은 모양으로 볼 글자 크기 단위 (pt) */
	private static final float SIZE_STEP = 0.5f;

	/** 섹션 번호 최대 증가 폭 (SectionSplitter와 같음) */
	private static final int MAX_SECTION_GAP = 2;

	/** 제목으로 인정할 최소 개수 */
	private static final int MIN_HEADINGS = 2;

	private SectionHeadings() {
	}

	/**
	 * 섹션 제목 줄 하나
	 * @param key 번호와 제목을 소문자·영숫자만 남겨 붙인 값 (예: "3modelarchitecture")
	 */
	public record Heading(int pageNumber, int number, String key) {
	}

	/** 섹션 제목 줄 (문서 순서). 찾지 못하면 빈 목록 */
	public static List<Heading> find(DocumentLayout layout) {
		if (layout == null || layout.pages().isEmpty()) return List.of();
		float body = bodySize(layout);
		if (body <= 0) return List.of();

		int lastPage = layout.bodyEnd().map(DocumentLayout.Position::pageNumber).orElse(Integer.MAX_VALUE);

		// 글자 모양별 후보 (문서 순서)
		Map<StyleKey, List<Heading>> byStyle = new LinkedHashMap<>();
		for (PageLayout page : layout.pages()) {
			if (page.pageNumber() > lastPage) break;
			for (TextLine line : page.lines()) {
				TextStyle style = line.style();
				if (!style.bold() && style.size() < body + LARGER_BY) continue;
				Matcher m = NUMBERED.matcher(line.text());
				if (!m.matches()) continue;
				int number = Integer.parseInt(m.group(1));
				byStyle.computeIfAbsent(StyleKey.of(style), k -> new ArrayList<>())
					.add(new Heading(page.pageNumber(), number, key(line.text())));
			}
		}

		List<Heading> best = List.of();
		float bestSize = 0;
		for (Map.Entry<StyleKey, List<Heading>> e : byStyle.entrySet()) {
			List<Heading> chain = longestChain(e.getValue());
			float size = e.getKey().size();
			if (chain.size() > best.size() || (chain.size() == best.size() && size > bestSize)) {
				best = chain;
				bestSize = size;
			}
		}
		return best.size() >= MIN_HEADINGS ? best : List.of();
	}

	/** 번호·제목이 같은 줄인지 (두 줄 제목이 잘린 경우를 위해 한쪽이 다른 쪽의 앞부분이어도 같다고 봄) */
	public static boolean matches(Heading heading, int pageNumber, String line) {
		if (heading.pageNumber() != pageNumber) return false;
		String k = key(line);
		return !k.isEmpty() && (k.startsWith(heading.key()) || heading.key().startsWith(k));
	}

	/** 1부터 이어지는 가장 긴 번호 줄 (1이 다시 나오면 새로 셈, 길이가 같으면 나중 것) */
	private static List<Heading> longestChain(List<Heading> candidates) {
		List<Heading> best = new ArrayList<>();
		List<Heading> current = new ArrayList<>();
		for (Heading h : candidates) {
			if (h.number() == 1) {
				current = new ArrayList<>(List.of(h));
			} else if (!current.isEmpty()) {
				int last = current.getLast().number();
				if (h.number() > last && h.number() <= last + MAX_SECTION_GAP) current.add(h);
			}
			if (current.size() >= best.size()) best = current;
		}
		return best;
	}

	/** 본문 글자 크기: 글자 수가 가장 많은 크기 */
	private static float bodySize(DocumentLayout layout) {
		Map<Float, Integer> chars = new HashMap<>();
		for (PageLayout page : layout.pages()) {
			for (TextLine line : page.lines()) {
				if (line.style().size() <= 0) continue;
				chars.merge(StyleKey.round(line.style().size()), line.text().length(), Integer::sum);
			}
		}
		return chars.entrySet().stream()
			.max(Map.Entry.comparingByValue())
			.map(Map.Entry::getKey)
			.orElse(0f);
	}

	private static String key(String text) {
		return text.toLowerCase().replaceAll("[^\\p{L}\\p{N}]", "");
	}

	/** 글자 모양 묶음 기준 (크기는 SIZE_STEP 단위로 반올림) */
	private record StyleKey(float size, boolean bold) {
		static StyleKey of(TextStyle style) {
			return new StyleKey(round(style.size()), style.bold());
		}

		static float round(float size) {
			return Math.round(size / SIZE_STEP) * SIZE_STEP;
		}
	}
}
