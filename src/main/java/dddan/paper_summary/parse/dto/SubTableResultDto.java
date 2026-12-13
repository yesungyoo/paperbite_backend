package dddan.paper_summary.parse.dto;

/**
 * PDF 파싱 결과 중 하위표 하나 (경로는 저장된 objectName, 없으면 null)
 */
public record SubTableResultDto(String label, String description, String tablePath,
	String imagePath, String descriptionPath) {
}
