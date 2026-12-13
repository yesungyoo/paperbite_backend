package dddan.paper_summary.parse.domain.model;

/**
 * 저장소에 올리는 자산 종류
 * - 저장 경로 형식과 Content-Type은 이 enum 한 곳에서만 정의한다.
 * - 하위표 자산은 부모 표 번호 폴더 아래 라벨 폴더에 둔다. (subTablePath)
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
	 * - 하위표 자산은 subTablePath를 쓴다.
	 */
	public String objectPath(String paperKey, int index) {
		if (isSubTable()) {
			throw new IllegalStateException(name() + "은 subTablePath로 경로를 만든다");
		}
		return keyPrefix(paperKey) + String.format("%s/%s-%03d.%s", dir, prefix, index, extension);
	}

	/**
	 * 하위표 저장 경로 (예: papers/{paperKey}/tables/table-002/subtable-a/table.csv)
	 * @param tableIndex 부모 표 순번 (부모 표 CSV·이미지와 같은 번호)
	 * @param label      하위표 라벨 (a~z 한 글자)
	 */
	public String subTablePath(String paperKey, int tableIndex, String label) {
		if (!isSubTable()) {
			throw new IllegalStateException(name() + "은 objectPath로 경로를 만든다");
		}
		if (tableIndex < 1 || label == null || !label.matches("[a-z]")) {
			throw new IllegalArgumentException("잘못된 하위표: tableIndex=" + tableIndex + ", label=" + label);
		}
		return keyPrefix(paperKey) + String.format("%s/table-%03d/subtable-%s/%s.%s", dir, tableIndex, label, prefix, extension);
	}

	public boolean isSubTable() {
		return this == SUBTABLE_CSV || this == SUBTABLE_PNG || this == SUBTABLE_DESCRIPTION;
	}

	public String contentType() {
		return contentType;
	}
}
