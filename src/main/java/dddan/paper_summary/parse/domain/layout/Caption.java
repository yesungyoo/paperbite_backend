package dddan.paper_summary.parse.domain.layout;

/**
 * 표·그림 캡션 ("Table 3:", "Figure 2.1:" 로 시작하는 줄)
 *
 * @param label 캡션 번호 ("3", "2.1", "H.11")
 * @param box   캡션 첫 줄의 영역
 */
public record Caption(int pageNumber, CaptionKind kind, String label, Box box) {

	/** "Table 3", "Figure 2.1" */
	public String name() {
		return (kind == CaptionKind.TABLE ? "Table " : "Figure ") + label;
	}
}
