package dddan.paper_summary.arxiv.service;

import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * arXiv 링크 또는 ID 문자열에서 논문 ID를 추출한다.
 * 지원 형식:
 * - 신형 ID: 1706.03762, 1706.03762v7
 * - 구형 ID: hep-th/9711200, math.GT/0309136v2
 * - arXiv:{id} 접두어, 인용 표기 뒤의 분류(예: "arXiv:1706.03762v7 [cs.CL]")
 * - https://arxiv.org/abs/{id}, /pdf/{id}(.pdf), /html/{id}, 끝 슬래시·쿼리·프래그먼트 포함
 * arXiv가 아닌 URL이거나 ID 형식이 아니면 빈 값을 반환한다.
 */
public final class ArxivIdExtractor {

	private static final Pattern NEW_ID = Pattern.compile("\\d{4}\\.\\d{4,5}(v\\d+)?");
	private static final Pattern OLD_ID = Pattern.compile("[a-z\\-]+(\\.[A-Z]{2})?/\\d{7}(v\\d+)?");
	private static final Pattern ARXIV_URL_PREFIX = Pattern.compile(
		"^(?:https?://)?(?:www\\.|export\\.)?arxiv\\.org/(?:abs|pdf|html)/", Pattern.CASE_INSENSITIVE);
	private static final Pattern ARXIV_ID_PREFIX = Pattern.compile("^arxiv:\\s*", Pattern.CASE_INSENSITIVE);

	private ArxivIdExtractor() {}

	public static Optional<String> extract(String input) {
		if (input == null || input.isBlank()) return Optional.empty();

		String s = input.trim();

		// arXiv: 접두어 제거
		s = ARXIV_ID_PREFIX.matcher(s).replaceFirst("");

		// 공백 뒤 내용 제거 (인용 표기의 "[cs.CL]" 등)
		String[] parts = s.split("\\s+", 2);
		s = parts[0];

		// 쿼리·프래그먼트 제거
		int cut = indexOfFirst(s, '?', '#');
		if (cut >= 0) s = s.substring(0, cut);

		// 끝 슬래시 제거
		while (s.endsWith("/")) s = s.substring(0, s.length() - 1);

		// arXiv URL이면 경로(ID) 부분만, 다른 사이트 URL이면 거부
		Matcher m = ARXIV_URL_PREFIX.matcher(s);
		if (m.find()) {
			s = s.substring(m.end());
		} else if (s.contains("://")) {
			return Optional.empty();
		}

		// .pdf 확장자 제거
		if (s.toLowerCase().endsWith(".pdf")) s = s.substring(0, s.length() - 4);

		if (NEW_ID.matcher(s).matches() || OLD_ID.matcher(s).matches()) {
			return Optional.of(s);
		}
		return Optional.empty();
	}

	private static int indexOfFirst(String s, char a, char b) {
		int i = s.indexOf(a);
		int j = s.indexOf(b);
		if (i < 0) return j;
		if (j < 0) return i;
		return Math.min(i, j);
	}
}