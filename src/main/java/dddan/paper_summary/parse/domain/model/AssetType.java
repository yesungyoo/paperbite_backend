package dddan.paper_summary.parse.domain.model;

/**
 * 저장소에 올리는 자산 종류
 * - 저장 경로 형식은 이 enum 한 곳에서만 정의한다.
 */
public enum AssetType {

	TABLE_CSV("tables", "table", "csv"),
	FIGURE_PNG("figures", "figure", "png"),
	PAGE_PNG("pages", "page", "png");

	private final String dir;
	private final String prefix;
	private final String extension;

	AssetType(String dir, String prefix, String extension) {
		this.dir = dir;
		this.prefix = prefix;
		this.extension = extension;
	}

	/**
	 * 저장 경로 (예: papers/{paperKey}/figures/figure-001.png)
	 */
	public String objectPath(String paperKey, int index) {
		return String.format("papers/%s/%s/%s-%03d.%s", paperKey, dir, prefix, index, extension);
	}
}