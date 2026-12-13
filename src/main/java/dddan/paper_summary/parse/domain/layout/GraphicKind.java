package dddan.paper_summary.parse.domain.layout;

public enum GraphicKind {
	/** 두께가 거의 없는 선 (표의 가로선·세로선, 축 등) */
	LINE,
	/** 면적이 있는 도형 (사각형, 곡선, 채운 영역) */
	SHAPE,
	/** 래스터 이미지 */
	IMAGE
}
