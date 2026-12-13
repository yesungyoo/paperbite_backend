package dddan.paper_summary.parse.domain.model;

/**
 * (a)(b)… 하위표로 된 표의 하위표 하나
 * - 경로는 업로드 전에는 로컬 경로, 업로드 후에는 objectName이다.
 * - tablePath가 null이면 CSV 추출에 실패한 하위표다.
 *
 * @param label             하위표 라벨 (a~z)
 * @param description       하위표 설명 문단 ("(a) ..." 로 시작)
 * @param dataRegion        표 데이터 영역
 * @param descriptionRegion 설명 문단 영역
 */
public record SubTableAsset(String label, String description, TableRegion dataRegion,
	TableRegion descriptionRegion, String tablePath, String imagePath, String descriptionPath) {
}
