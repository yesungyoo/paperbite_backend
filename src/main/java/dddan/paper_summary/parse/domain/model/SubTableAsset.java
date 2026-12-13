package dddan.paper_summary.parse.domain.model;

/** Paths are local before upload and object keys afterwards. A null CSV marks failed extraction. */
public record SubTableAsset(String label, String description, TableRegion dataRegion,
    TableRegion descriptionRegion, String tablePath, String imagePath, String descriptionPath) {}
