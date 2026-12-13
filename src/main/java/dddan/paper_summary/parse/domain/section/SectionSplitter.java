package dddan.paper_summary.parse.domain.section;

import dddan.paper_summary.parse.domain.model.SectionAsset;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 논문 텍스트를 번호 헤더("1 Introduction") 기준으로 섹션으로 나눈다.
 * - 페이지별 텍스트를 받으면, 헤더를 찾은 페이지를 섹션 시작 페이지(startPage)로 함께 기록한다.
 *   (본문 분리와 시작 페이지 탐지가 같은 규칙·같은 한 번의 순회로 이뤄지므로 둘이 어긋나지 않는다)
 * - 헤더 패턴에 맞지만 제목 필터를 통과하지 못한 줄(연도로 시작하는 문장, 표 숫자 행 등)은 본문으로 취급한다.
 * - 번호 헤더를 하나도 찾지 못하면(텍스트가 비어 있는 경우 포함) FULL_TEXT 섹션 하나를 만든다.
 * - 목차·Abstract 건너뛰기는 첫 번호 헤더 전에만 적용한다.
 *
 * NOTE:
 * 숫자 없는 섹션 헤더(예: "Introduction")나 로마 숫자 헤더는 지원하지 않는다.
 */
public final class SectionSplitter {

	private static final Pattern TOP_LEVEL_HEADER_PATTERN =
		Pattern.compile("^\\s*(\\d+)\\s*(?:[\\.:\\)]\\s*)?\\s+(.+?)\\s*$");

	/** 섹션 번호 상한 (연도 등 큰 숫자를 헤더로 오인하지 않도록) */
	private static final int MAX_SECTION_NO = 100;

	/** 섹션 번호 최대 증가 폭 (헤더 하나를 놓쳐도 이어갈 수 있도록 +2까지 허용) */
	private static final int MAX_SECTION_GAP = 2;

	/** 제목 최대 길이 (더 길면 본문 문장으로 봄) */
	private static final int MAX_TITLE_LENGTH = 80;

	/** 쉼표가 있는 제목의 최대 길이 (더 길면 문장으로 봄) */
	private static final int MAX_TITLE_LENGTH_WITH_COMMA = 30;

	/** 숫자만으로 된 단어 (예: "27.94", "5", "80%") */
	private static final Pattern NUMERIC_TOKEN_PATTERN =
		Pattern.compile("\\d+(\\.\\d+)?%?");

	/** 목차 점선 리더 + 페이지 번호 라인 (예: "1 Introduction .......... 3") */
	private static final Pattern TOC_DOTS_PAGE_PATTERN =
		Pattern.compile("^\\s*(?:\\d+(?:\\.\\d+)*|[A-Z]|Appendix\\s+[A-Z])\\s+.+?\\.{2,}\\s*\\d+\\s*$",
			Pattern.CASE_INSENSITIVE);

	/** 목차 시작 감지(블록 스킵용) */
	private static final Pattern TOC_START_PATTERN =
		Pattern.compile("^\\s*(contents|table\\s+of\\s+contents)\\s*$", Pattern.CASE_INSENSITIVE);

	/**
	 * Abstract 시작 감지
	 * - "Abstract" 단독 줄, 또는 "Abstract." / "Abstract:" / "Abstract—" 처럼 구두점이 붙은 경우만 인정
	 * - "abstract syntax tree ..." 같은 일반 문장은 제외
	 */
	private static final Pattern ABSTRACT_START_PATTERN =
		Pattern.compile("^\\s*abstract\\s*(?:[.:\\-\u2013\u2014].*)?$", Pattern.CASE_INSENSITIVE);

	/** References 이후는 섹션에 포함하지 않음 */
	private static final Pattern REFERENCES_PATTERN =
		Pattern.compile("^\\s*references\\s*$", Pattern.CASE_INSENSITIVE);

	private static final String FULL_TEXT_TITLE = "FULL_TEXT";

	private SectionSplitter() {}

	/**
	 * 페이지별 텍스트로 섹션을 나누고 시작 페이지를 기록한다. (pageTexts의 index+1 = 페이지 번호)
	 */
	public static List<SectionAsset> split(Long paperId, List<String> pageTexts) {
		return splitPages(paperId, pageTexts != null ? pageTexts : List.of(), true);
	}

	/**
	 * 페이지 정보 없이 전체 텍스트로 섹션을 나눈다. (startPage는 0)
	 */
	public static List<SectionAsset> split(Long paperId, String fullText) {
		return splitPages(paperId, List.of(fullText != null ? fullText : ""), false);
	}

	private static List<SectionAsset> splitPages(Long paperId, List<String> pages, boolean pageAware) {
		List<SectionAsset> sections = new ArrayList<>();

		String currentTitle = null;
		int currentStartPage = 0;
		StringBuilder currentContent = new StringBuilder();
		int sectionOrder = 0;

		boolean skippingTocBlock = false;
		boolean skippingAbstractBlock = false;

		Integer lastAcceptedSectionNo = null;

		pageLoop:
		for (int p = 0; p < pages.size(); p++) {
			String pageText = pages.get(p) != null ? pages.get(p) : "";

			for (String raw : pageText.split("\\R")) {
				String line = raw.trim();
				if (line.isEmpty()) continue;

				// 목차 점선+페이지번호 제거
				if (TOC_DOTS_PAGE_PATTERN.matcher(line).matches()) continue;

				// 목차·Abstract 블록은 첫 섹션 헤더 전에만 건너뜀
				// (본문 안의 "abstract ..." 줄이나 "Contents" 줄로 본문이 사라지지 않도록)
				boolean beforeFirstSection = (currentTitle == null);

				// 목차 블록 시작
				if (beforeFirstSection && !skippingTocBlock && TOC_START_PATTERN.matcher(line).matches()) {
					skippingTocBlock = true;
					continue;
				}

				// Abstract 시작
				if (beforeFirstSection && !skippingAbstractBlock && ABSTRACT_START_PATTERN.matcher(line).matches()) {
					skippingAbstractBlock = true;
					continue;
				}

				// References 만나면 종료
				if (REFERENCES_PATTERN.matcher(line).matches()) break pageLoop;

				// Top-level 헤더 판정
				boolean isValidTopHeader = false;
				int headerNo = -1;
				String headerTitle = null;

				Matcher m = TOP_LEVEL_HEADER_PATTERN.matcher(line);
				if (m.matches()) {
					String title = m.group(2).trim();
					Integer no = parseSectionNo(m.group(1));

					// 필터를 통과하지 못하면 헤더가 아닐 뿐, 줄은 아래에서 본문으로 누적
					if (no != null && no < MAX_SECTION_NO && isHeaderTitle(title)) {
						// 첫 섹션은 1만 허용, 이후는 이전 번호보다 크고 최대 +2까지
						if (lastAcceptedSectionNo == null) {
							isValidTopHeader = (no == 1);
						} else {
							isValidTopHeader = no > lastAcceptedSectionNo
								&& no <= lastAcceptedSectionNo + MAX_SECTION_GAP;
						}

						if (isValidTopHeader) {
							headerNo = no;
							headerTitle = title;
						}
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

				// 유효한 top-level 헤더면 섹션 전환
				if (isValidTopHeader) {
					if (currentTitle != null) {
						sections.add(section(paperId, sectionOrder, currentTitle, currentContent, currentStartPage));
					}

					sectionOrder++;
					currentTitle = headerNo + " " + headerTitle;
					currentStartPage = pageAware ? p + 1 : 0;
					currentContent.setLength(0);

					lastAcceptedSectionNo = headerNo;
					continue;
				}

				// 첫 유효 섹션 전 텍스트는 버림(표지/저자/키워드 등)
				if (currentTitle == null) continue;

				// 본문 누적
				if (!currentContent.isEmpty()) currentContent.append("\n");
				currentContent.append(line);
			}
		}

		// 마지막 섹션 저장
		if (currentTitle != null) {
			sections.add(section(paperId, sectionOrder, currentTitle, currentContent, currentStartPage));
		}

		// 번호 헤더를 하나도 못 찾으면(텍스트가 비어 있는 경우 포함) 전체를 하나의 섹션으로
		if (sections.isEmpty()) {
			sections.add(SectionAsset.builder()
				.paperId(paperId)
				.sectionOrder(1)
				.title(FULL_TEXT_TITLE)
				.content(String.join("\n\n", pages).trim())
				.startPage(pageAware ? 1 : 0)
				.build());
		}

		return sections;
	}

	private static SectionAsset section(Long paperId, int order, String title, StringBuilder content, int startPage) {
		return SectionAsset.builder()
			.paperId(paperId)
			.sectionOrder(order)
			.title(title)
			.content(content.toString().trim())
			.startPage(startPage)
			.build();
	}

	/** 헤더 번호 파싱. 너무 긴 숫자(parseInt 오버플로)는 null */
	private static Integer parseSectionNo(String digits) {
		try {
			return Integer.parseInt(digits);
		} catch (NumberFormatException e) {
			return null;
		}
	}

	/**
	 * 헤더 제목으로 볼 수 있는지
	 * - 너무 길지 않음
	 * - 쉼표가 있으면 짧아야 함 (문장 제외)
	 * - 글자로 시작 (표의 숫자 행 "16 32 32 4.91" 제외)
	 * - 숫자만으로 된 단어가 없음 ("layers 27.94 27.88", "plain-20 5" 제외)
	 */
	private static boolean isHeaderTitle(String title) {
		if (title.isEmpty() || title.length() > MAX_TITLE_LENGTH) return false;
		if (title.contains(",") && title.length() > MAX_TITLE_LENGTH_WITH_COMMA) return false;
		if (!Character.isLetter(title.charAt(0))) return false;
		return !hasNumericToken(title);
	}

	/** 제목에 숫자만으로 된 단어가 하나라도 있으면 true */
	private static boolean hasNumericToken(String title) {
		for (String token : title.split("\\s+")) {
			if (NUMERIC_TOKEN_PATTERN.matcher(token).matches()) return true;
		}
		return false;
	}
}