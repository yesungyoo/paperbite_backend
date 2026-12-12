package dddan.paper_summary.parse.domain.section;

import dddan.paper_summary.parse.domain.model.SectionAsset;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** * NOTE:
 * 현재 구현은 PDF 텍스트 파싱의 안정성을 우선하여
 * "숫자 + 제목" 형식의 Top-level 섹션(예: "1 Introduction")만을 섹션 구분 기준으로 사용한다.
 * 숫자 없는 섹션 헤더(예: "Introduction")나 다양한 논문 포맷에 대한 지원은
 * 추후 파싱 정확도 개선 단계에서 확장 가능하도록 설계되어 있다.
 *
 * ⚠ SectionSplitter와 헤더 판정 규칙(패턴, 제목 필터, 번호 증가 규칙)이 반드시 같아야 한다.
 *   두 결과의 섹션 순서가 어긋나면 표/그림이 잘못된 섹션에 매핑된다.
 */
public final class SectionStartPageDetector {

	private SectionStartPageDetector() {}

	// SectionSplitter와 동일한 패턴
	private static final Pattern TOP_LEVEL_HEADER_PATTERN =
		Pattern.compile("^\\s*(\\d+)\\s*(?:[\\.:\\)]\\s*)?\\s+(.+?)\\s*$");

	/** 섹션 번호 상한 (SectionSplitter와 동일) */
	private static final int MAX_SECTION_NO = 100;

	/** 섹션 번호 최대 증가 폭 (SectionSplitter와 동일) */
	private static final int MAX_SECTION_GAP = 2;

	/** 숫자만으로 된 단어 (SectionSplitter와 동일) */
	private static final Pattern NUMERIC_TOKEN_PATTERN =
		Pattern.compile("\\d+(\\.\\d+)?%?");

	private static final Pattern TOC_DOTS_PAGE_PATTERN =
		Pattern.compile(
			"^\\s*(?:\\d+(?:\\.\\d+)*|[A-Z]|Appendix\\s+[A-Z])\\s+.+?\\.{2,}\\s*\\d+\\s*$",
			Pattern.CASE_INSENSITIVE
		);

	private static final Pattern TOC_START_PATTERN =
		Pattern.compile("^\\s*(contents|table\\s+of\\s+contents)\\s*$",
			Pattern.CASE_INSENSITIVE);

	private static final Pattern ABSTRACT_START_PATTERN =
		Pattern.compile("^\\s*abstract\\b.*$", Pattern.CASE_INSENSITIVE);

	private static final Pattern REFERENCES_PATTERN =
		Pattern.compile("^\\s*references\\s*$", Pattern.CASE_INSENSITIVE);

	/**
	 * @param pageTexts page별 텍스트 (index+1 == pageNumber)
	 * @param sections  SectionSplitter 결과(섹션 개수/순서 힌트용)
	 * @return sectionOrder(1부터) -> 섹션 시작 pageNumber
	 */
	public static Map<Integer, Integer> detect(List<String> pageTexts,
		List<SectionAsset> sections) {

		Map<Integer, Integer> result = new LinkedHashMap<>();
		if (pageTexts == null || pageTexts.isEmpty()) return result;
		if (sections == null || sections.isEmpty()) return result;

		boolean skippingTocBlock = false;
		boolean skippingAbstractBlock = false;
		Integer lastAcceptedSectionNo = null;

		int sectionOrder = 0;

		for (int pageIdx = 0; pageIdx < pageTexts.size(); pageIdx++) {
			int pageNumber = pageIdx + 1;
			String pageText = pageTexts.get(pageIdx);
			if (pageText == null || pageText.isBlank()) continue;

			String[] lines = pageText.split("\\R");

			for (String raw : lines) {
				String line = raw.trim();
				if (line.isEmpty()) continue;

				// 목차 점선+페이지번호 제거
				if (TOC_DOTS_PAGE_PATTERN.matcher(line).matches()) continue;

				// 목차 블록 시작
				if (!skippingTocBlock && TOC_START_PATTERN.matcher(line).matches()) {
					skippingTocBlock = true;
					continue;
				}

				// Abstract 시작
				if (!skippingAbstractBlock && ABSTRACT_START_PATTERN.matcher(line).matches()) {
					skippingAbstractBlock = true;
					continue;
				}

				// References 만나면 종료
				if (REFERENCES_PATTERN.matcher(line).matches()) return result;

				Matcher m = TOP_LEVEL_HEADER_PATTERN.matcher(line);

				boolean isValidTopHeader = false;
				int headerNo = -1;

				if (m.matches()) {
					String headerNoStr = m.group(1);
					String headerTitle = m.group(2).trim();

					// (1) 제목이 너무 길면(본문일 가능성) 제외 - Splitter와 동일
					if (headerTitle.length() > 80) continue;

					// (2) 쉼표가 있는 긴 문장형 제목 제외 - Splitter와 동일
					if (headerTitle.contains(",") && headerTitle.length() > 30) continue;

					// (3) 제목은 글자로 시작해야 함 (표의 숫자 행 "16 32 32 4.91" 제외) - Splitter와 동일
					if (!Character.isLetter(headerTitle.charAt(0))) continue;

					// (5) 숫자만으로 된 단어가 있으면 제외 ("layers 27.94 27.88") - Splitter와 동일
					if (hasNumericToken(headerTitle)) continue;

					try {
						headerNo = Integer.parseInt(headerNoStr);

						// (4) 연도 등 큰 숫자 제외 - Splitter와 동일
						if (headerNo >= MAX_SECTION_NO) continue;

						// Splitter와 동일한 증가 규칙
						// - 첫 헤더는 1만 허용
						// - 이후는 이전 번호보다 크고, 최대 +2까지만 인정
						if (lastAcceptedSectionNo == null) {
							isValidTopHeader = (headerNo == 1);
						} else {
							isValidTopHeader = headerNo > lastAcceptedSectionNo
								&& headerNo <= lastAcceptedSectionNo + MAX_SECTION_GAP;
						}
					} catch (NumberFormatException ignore) {
						// 숫자가 너무 길면 헤더 후보에서 제외
					}
				}

				// 목차/Abstract 스킵 처리 (유효 헤더 만나면 종료)
				if (skippingTocBlock) {
					if (isValidTopHeader) skippingTocBlock = false;
					else continue;
				}
				if (skippingAbstractBlock) {
					if (isValidTopHeader) skippingAbstractBlock = false;
					else continue;
				}

				// 유효한 top-level 헤더면 섹션 시작 페이지 기록
				// (한 페이지에서 여러 섹션이 시작될 수 있으므로 break 하지 않음)
				if (isValidTopHeader) {
					sectionOrder++;
					result.put(sectionOrder, pageNumber);
					lastAcceptedSectionNo = headerNo;
				}
			}

			// Splitter가 만든 섹션 개수만큼 찾았으면 조기 종료
			if (sectionOrder >= sections.size()) break;
		}

		return result;
	}

	/** 제목에 숫자만으로 된 단어가 하나라도 있으면 true (SectionSplitter와 동일) */
	private static boolean hasNumericToken(String title) {
		for (String token : title.split("\\s+")) {
			if (NUMERIC_TOKEN_PATTERN.matcher(token).matches()) return true;
		}
		return false;
	}
}