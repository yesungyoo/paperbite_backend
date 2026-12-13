package dddan.paper_summary.parse.domain.model;

/**
 * 저장소에 올리는 자산 종류
 * - 저장 경로 형식과 Content-Type은 이 enum 한 곳에서만 정의한다.
 */
public enum AssetType {

	TABLE_CSV("tables", "table", "csv", "text/csv"),
	TABLE_PNG("tables", "table", "png", "image/png"),
	SUBTABLE_CSV("tables", "table", "csv", "text/csv"),
    SUBTABLE_PNG("tables", "table", "png", "image/png"),
    SUBTABLE_DESCRIPTION("tables", "description", "txt", "text/plain"),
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
		if (this == SUBTABLE_CSV || this == SUBTABLE_PNG || this == SUBTABLE_DESCRIPTION) {
            int parent = index / 100;
            int child = index % 100;
            if (parent < 1 || child < 1 || child > 26) throw new IllegalArgumentException("Invalid subtable index");
            return keyPrefix(paperKey) + String.format(java.util.Locale.ROOT,
                "tables/table-%03d/subtable-%c/%s.%s", parent, 'a' + child - 1, prefix, extension);
        }
        return keyPrefix(paperKey) + String.format("%s/%s-%03d.%s", dir, prefix, index, extension);
	}

	public static int subTableIndex(int parent, String label) {
        if (parent < 1 || label == null || !label.matches("[a-z]")) {
            throw new IllegalArgumentException("Invalid subtable identity");
        }
        return Math.addExact(Math.multiplyExact(parent, 100), label.charAt(0) - 'a' + 1);
    }

    public String contentType() {
		return contentType;
	}
}