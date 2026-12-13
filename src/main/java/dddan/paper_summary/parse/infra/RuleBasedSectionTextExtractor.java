package dddan.paper_summary.parse.infra;

import dddan.paper_summary.parse.domain.SectionTextExtractor;
import dddan.paper_summary.common.error.DomainException;
import dddan.paper_summary.parse.domain.layout.DocumentLayout;
import dddan.paper_summary.parse.domain.model.PaperRef;
import dddan.paper_summary.parse.domain.model.SectionAsset;
import dddan.paper_summary.parse.domain.model.TextAsset;
import dddan.paper_summary.parse.domain.section.SectionHeadings;
import dddan.paper_summary.parse.domain.section.SectionSplitter;
import org.springframework.stereotype.Component;

import java.util.List;

/**
 * 이미 추출된 논문 텍스트를 번호 헤더 규칙으로 섹션 단위로 나누는 구현체
 * - 페이지별 텍스트가 있으면 섹션 시작 페이지까지 함께 기록한다.
 * - 레이아웃에서 글자 모양으로 찾은 제목 줄이 있으면 그 줄만 섹션 제목으로 본다.
 * - 항상 섹션을 1개 이상 반환한다. (헤더가 없거나 텍스트가 비면 FULL_TEXT 섹션 하나)
 *   → 섹션을 정할 수 없는 표·그림도 1번 섹션에 붙어 AI 요청에서 빠지지 않는다.
 */
@Component
public class RuleBasedSectionTextExtractor implements SectionTextExtractor {

	@Override
	public List<SectionAsset> extract(PaperRef ref, TextAsset text, DocumentLayout layout) throws DomainException {
		if (text != null && text.getPageTexts() != null && !text.getPageTexts().isEmpty()) {
			return SectionSplitter.split(ref.getPaperId(), text.getPageTexts(), SectionHeadings.find(layout));
		}

		String fullText = (text != null) ? text.getFullText() : null;
		return SectionSplitter.split(ref.getPaperId(), fullText);
	}
}