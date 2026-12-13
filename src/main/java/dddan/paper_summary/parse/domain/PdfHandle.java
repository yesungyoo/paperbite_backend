package dddan.paper_summary.parse.domain;

import dddan.paper_summary.parse.domain.model.PaperRef;

/**
 * 요청 하나에서 한 번만 연 PDF 문서
 * - 추출기들이 같은 문서를 공유한다. (텍스트·표·그림·수식·렌더링이 각자 다시 열지 않도록)
 * - 도메인은 PDF 라이브러리를 모르므로 인터페이스만 둔다. 실제 문서는 infra 구현이 가진다.
 * - 연 쪽(ParseService)이 닫는다. 추출기는 닫지 않는다.
 */
public interface PdfHandle extends AutoCloseable {

	/** 이 문서의 논문 참조 정보 (작업 폴더 경로 포함) */
	PaperRef ref();

	int pageCount();

	/** 닫기 실패는 결과에 영향이 없으므로 예외를 던지지 않는다. */
	@Override
	void close();
}
