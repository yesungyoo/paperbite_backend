package dddan.paper_summary.parse.domain.layout;

/**
 * 줄의 글자 모양
 * @param size 줄에서 가장 큰 글자 크기 (pt)
 * @param bold 글자의 절반 넘게 굵은 글꼴인지
 */
public record TextStyle(float size, boolean bold) {

	/** 글자 모양을 모르는 줄 (테스트 등에서 만든 줄) */
	public static final TextStyle UNKNOWN = new TextStyle(0, false);
}
