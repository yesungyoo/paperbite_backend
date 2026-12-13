package dddan.paper_summary.parse.domain;

import dddan.paper_summary.common.error.DomainException;
import dddan.paper_summary.parse.domain.layout.DocumentLayout;
import dddan.paper_summary.parse.domain.model.PaperRef;
import dddan.paper_summary.parse.domain.model.SectionAsset;
import dddan.paper_summary.parse.domain.model.TextAsset;

import java.util.List;

/**
 * 이미 추출된 전체 텍스트를 섹션 단위로 나누는 포트
 * - PDF를 다시 읽지 않고 TextExtractor 결과를 받아서 사용한다.
 * - 레이아웃의 글자 모양은 섹션 제목 줄을 가리는 데 쓴다. (없으면 텍스트만으로 판단)
 */
public interface SectionTextExtractor {
	List<SectionAsset> extract(PaperRef ref, TextAsset text, DocumentLayout layout) throws DomainException;
}
