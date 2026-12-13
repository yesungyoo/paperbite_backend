// TableExtractor.java
package dddan.paper_summary.parse.domain;

import java.util.List;
import dddan.paper_summary.parse.domain.layout.DocumentLayout;
import dddan.paper_summary.parse.domain.model.TableAsset;
import dddan.paper_summary.common.error.DomainException;

/** 표(table) 추출 전용 포트. 표 위치는 레이아웃의 캡션으로 찾는다. */
public interface TableExtractor {
    List<TableAsset> extract(PdfHandle pdf, DocumentLayout layout) throws DomainException;
}
