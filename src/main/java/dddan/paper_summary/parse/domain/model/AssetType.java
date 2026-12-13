package dddan.paper_summary.parse.domain.model;

/**
 * 저장소에 올리는 자산 종류
 * - 저장 경로 형식과 Content-Type은 이 enum 한 곳에서만 정의한다.
 */
public enum AssetType {

	TABLE_CSV("tables", "table", "csv", "text/csv"),
	FIGURE_PNG("figures", "figure", "png", "image/png"),
	PAGE_PNG("pages", "page", "png", "image/png");

	private final String dir;
	private final String prefix;
	private final String extension;
	private final String contentType;

	AssetType(String dir, String prefix, String extension, String contentType) {
		this.dir = dir;
		this.prefix = prefix;
		this.extension = extension;
		this.contentType = contentType;
	}

	/**
	 * 저장 경로 = objectName (예: papers/{paperKey}/figures/figure-001.png)
	 */
	public String objectPath(String paperKey, int index) {
		return String.format("papers/%s/%s/%s-%03d.%s", paperKey, dir, prefix, index, extension);
	}

	public String contentType() {
		return contentType;
	}
}