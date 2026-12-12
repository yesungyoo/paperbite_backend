package dddan.paper_summary.parse.domain;

import dddan.paper_summary.parse.domain.error.DomainException;
import dddan.paper_summary.parse.domain.model.PaperRef;
import dddan.paper_summary.parse.domain.model.SectionAsset;
import dddan.paper_summary.parse.domain.model.TextAsset;

import java.util.List;

/**
 * 이미 추출된 전체 텍스트를 섹션 단위로 나누는 포트
 * - PDF를 다시 읽지 않고 TextExtractor 결과를 받아서 사용한다.
 */
public interface SectionTextExtractor {
	List<SectionAsset> extract(PaperRef ref, TextAsset text) throws DomainException;
}
