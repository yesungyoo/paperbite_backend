package dddan.paper_summary.parse.domain.section;

import dddan.paper_summary.parse.domain.model.SectionAsset;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public final class SectionSplitter {

	/**
	 * NOTE:
	 * 현재 구현은 PDF 텍스트 파싱의 안정성을 우선하여
	 * "숫자 + 제목" 형식의 Top-level 섹션(예: "1 Introduction")만을
	 * 섹션 구분 기준으로 사용한다.
	 * 숫자 없는 섹션 헤더(예: "Introduction")나
	 * 다양한 논문 포맷에 대한 지원은
	 * 추후 파싱 정확도 개선 단계에서 확장 가능하도록 설계되어 있다.
	 *
	 * ⚠ SectionStartPageDetector와 헤더 판정 규칙(패턴, 제목 필터, 번호 증가 규칙)이 반드시 같아야 한다.
	 */


	private static final Pattern TOP_LEVEL_HEADER_PATTERN =
		Pattern.compile("^\\s*(\\d+)\\s*(?:[\\.:\\)]\\s*)?\\s+(.+?)\\s*$");

	/** 섹션 번호 상한 (연도 등 큰 숫자를 헤더로 오인하지 않도록) */
	private static final int MAX_SECTION_NO = 100;

	/** 섹션 번호 최대 증가 폭 (헤더 하나를 놓쳐도 이어갈 수 있도록 +2까지 허용) */
	private static final int MAX_SECTION_GAP = 2;

	/** 숫자만으로 된 단어 (예: "27.94", "5", "80%") */
	private static final Pattern NUMERIC_TOKEN_PATTERN =
		Pattern.compile("\\d+(\\.\\d+)?%?");

	/**
	 *  목차 점선 리더 + 페이지 번호 라인 제거
	 * 예)
	 * - 1 Introduction .......... 3
	 * - 2.1 Machine Translation .... 5
	 * - Appendix A .... 12
	 */
	private static final Pattern TOC_DOTS_PAGE_PATTERN =
		Pattern.compile("^\\s*(?:\\d+(?:\\.\\d+)*|[A-Z]|Appendix\\s+[A-Z])\\s+.+?\\.{2,}\\s*\\d+\\s*$",
			Pattern.CASE_INSENSITIVE);

	/**  목차 시작 감지(블록 스킵용) */
	private static final Pattern TOC_START_PATTERN =
		Pattern.compile("^\\s*(contents|table\\s+of\\s+contents)\\s*$", Pattern.CASE_INSENSITIVE);

	/**
	 * Abstract 시작 감지
	 * - "Abstract" 단독 라인뿐 아니라
	 * - "Abstract. This paper ..."처럼 같은 줄에 붙어도 감지
	 */
	private static final Pattern ABSTRACT_START_PATTERN =
		Pattern.compile("^\\s*abstract\\b.*$", Pattern.CASE_INSENSITIVE);

	/** (선택) References제거 */
	private static final Pattern REFERENCES_PATTERN =
		Pattern.compile("^\\s*references\\s*$", Pattern.CASE_INSENSITIVE);

	private SectionSplitter() {}

	public static List<SectionAsset> split(Long paperId, String fullText) {
		String[] lines = fullText.split("\\R");
		List<SectionAsset> sections = new ArrayList<>();

		String currentTitle = null;
		StringBuilder currentContent = new StringBuilder();
		int sectionOrder = 0;

		boolean skippingTocBlock = false;
		boolean skippingAbstractBlock = false;

		Integer lastAcceptedSectionNo = null;

		for (String raw : lines) {
			String line = (raw == null) ? "" : raw.trim();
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

			// References 만나면 종료(원하면 break 제거)
			if (REFERENCES_PATTERN.matcher(line).matches()) break;

			Matcher m = TOP_LEVEL_HEADER_PATTERN.matcher(line);

			// Top-level 헤더 후보면 추가 검증
			boolean isValidTopHeader = false;
			int headerNo = -1;
			String headerTitle = null;

			if (m.matches()) {
				headerTitle = m.group(2).trim();

				// (1) 제목이 너무 길면(본문일 가능성) 제외
				if (headerTitle.length() > 80) {
					continue;
				}

				// (2) 제목에 쉼표가 과도하거나 문장형이면 제외(원하면 더 세게)
				if (headerTitle.contains(",") && headerTitle.length() > 30) {
					continue;
				}

				// (3) 제목은 글자로 시작해야 함 (표의 숫자 행 "16 32 32 4.91" 제외) - Detector와 동일
				if (!Character.isLetter(headerTitle.charAt(0))) {
					continue;
				}

				// (5) 숫자만으로 된 단어가 있으면 제외 ("layers 27.94 27.88", "plain-20 5") - Detector와 동일
				if (hasNumericToken(headerTitle)) {
					continue;
				}

				// 숫자가 너무 길면 parseInt 오버플로 → 헤더 후보에서 제외 (Detector와 동일)
				try {
					headerNo = Integer.parseInt(m.group(1));
				} catch (NumberFormatException e) {
					continue;
				}

				// (4) 연도 등 큰 숫자 제외 ("2014) methods. ..." 같은 줄) - Detector와 동일
				if (headerNo >= MAX_SECTION_NO) {
					continue;
				}

				// 핵심 규칙:
				// - 첫 섹션은 1만 허용
				// - 이후는 이전 번호보다 크고, 최대 +2까지만 인정
				//   => 본문 리스트/표 행/캡션의 숫자를 헤더로 오인 방지
				if (lastAcceptedSectionNo == null) {
					isValidTopHeader = (headerNo == 1);
				} else {
					isValidTopHeader = headerNo > lastAcceptedSectionNo
						&& headerNo <= lastAcceptedSectionNo + MAX_SECTION_GAP;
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
				// 이전 섹션 저장
				if (currentTitle != null) {
					sections.add(SectionAsset.builder()
						.paperId(paperId)
						.sectionOrder(sectionOrder)
						.title(currentTitle)
						.content(currentContent.toString().trim())
						.build());
				}

				sectionOrder++;
				currentTitle = headerNo + " " + headerTitle;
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

		// 마지막 섹션 저장
		if (currentTitle != null) {
			sections.add(SectionAsset.builder()
				.paperId(paperId)
				.sectionOrder(sectionOrder)
				.title(currentTitle)
				.content(currentContent.toString().trim())
				.build());
		}

		// 섹션을 하나도 못 찾으면 통짜
		if (sections.isEmpty()) {
			sections.add(SectionAsset.builder()
				.paperId(paperId)
				.sectionOrder(1)
				.title("FULL_TEXT")
				.content(fullText.trim())
				.build());
		}

		return sections;
	}

	/** 제목에 숫자만으로 된 단어가 하나라도 있으면 true */
	private static boolean hasNumericToken(String title) {
		for (String token : title.split("\\s+")) {
			if (NUMERIC_TOKEN_PATTERN.matcher(token).matches()) return true;
		}
		return false;
	}
}