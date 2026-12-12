package dddan.paper_summary.parse.infra;

import dddan.paper_summary.parse.domain.SectionTextExtractor;
import dddan.paper_summary.parse.domain.error.DomainException;
import dddan.paper_summary.parse.domain.model.PaperRef;
import dddan.paper_summary.parse.domain.model.SectionAsset;

import dddan.paper_summary.parse.domain.model.TextAsset;
import dddan.paper_summary.parse.domain.section.SectionSplitter;

import org.springframework.stereotype.Component;

import java.util.List;

/**
 * 이미 추출된 논문 전체 텍스트를
 * 섹션 단위(Introduction, Method, Conclusion 등)로 분리하는 클래스
 * - infra 계층 구현체
 * - PDF를 다시 읽지 않고, TextExtractor 결과(fullText)를 받아 섹션 분리만 담당
 */
@Component
public class RuleBasedSectionTextExtractor implements SectionTextExtractor {


	/**
	 * 전체 텍스트(TextAsset)를 섹션 단위 텍스트 자산(SectionAsset) 목록으로 나눈다.
	 *
	 * @param ref  논문 식별 정보
	 * @param text TextExtractor가 추출한 전체 텍스트
	 * @return 섹션 단위로 분리된 텍스트 자산 리스트
	 * @throws DomainException 텍스트 처리 중 오류 발생 시
	 */

	@Override
	public List<SectionAsset> extract(PaperRef ref, TextAsset text) throws DomainException {
		// 이미 추출된 텍스트가 없으면 섹션도 없음
		if (text == null || text.getFullText() == null || text.getFullText().isBlank()) {
			return List.of();
		}

		// fullText 기준으로 섹션 나누기
		return SectionSplitter.split(
			ref.getPaperId(),
			text.getFullText()
		);
	}
}
