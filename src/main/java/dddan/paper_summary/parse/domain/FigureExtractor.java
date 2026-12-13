// FigureExtractor.java
package dddan.paper_summary.parse.domain;

import java.util.List;
import dddan.paper_summary.parse.domain.layout.DocumentLayout;
import dddan.paper_summary.parse.domain.model.FigureAsset;
import dddan.paper_summary.common.error.DomainException;

/** 그림/그래프/이미지 추출 전용 포트. 그림 위치는 레이아웃의 캡션으로 찾는다. */
public interface FigureExtractor {
    List<FigureAsset> extract(PdfHandle pdf, DocumentLayout layout) throws DomainException;
}
