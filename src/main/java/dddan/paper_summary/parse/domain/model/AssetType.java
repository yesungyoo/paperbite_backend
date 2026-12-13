package dddan.paper_summary.parse.domain.model;

/**
 * 저장소에 올리는 자산 종류
 * - 저장 경로 형식과 Content-Type은 이 enum 한 곳에서만 정의한다.
 */
public enum AssetType {

	TABLE_CSV("tables", "table", "csv", "text/csv"),
	TABLE_PNG("tables", "table", "png", "image/png"),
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
	 * 논문 하나의 자산이 모이는 경로 (예: papers/{paperKey}/)
	 */
	public static String keyPrefix(String paperKey) {
		return "papers/" + paperKey + "/";
	}

	/**
	 * 저장 경로 = objectName (예: papers/{paperKey}/figures/figure-001.png)
	 */
	public String objectPath(String paperKey, int index) {
		return keyPrefix(paperKey) + String.format("%s/%s-%03d.%s", dir, prefix, index, extension);
	}

	public String contentType() {
		return contentType;
	}
}