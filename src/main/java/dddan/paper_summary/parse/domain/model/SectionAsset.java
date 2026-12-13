package dddan.paper_summary.parse.domain.model;

import lombok.Builder;
import lombok.Getter;

/**
 * 논문 본문을 섹션 단위로 나눈 결과
 * - sectionOrder: 1, 2, 3... (번호 헤더 순서)
 * - startPage: 섹션 헤더가 있는 페이지 (1부터, 페이지 정보 없이 나눈 경우 0)
 *   → 표·그림을 섹션에 연결할 때 사용
 */
@Getter
@Builder
public class SectionAsset {
	private final Long paperId;
	private final int sectionOrder;  // 1,2,3...
	private final String title;      // "1 Introduction"
	private final String content;    // 섹션 본문
	private final int startPage;     // 섹션 시작 페이지 (1부터, 모르면 0)
}