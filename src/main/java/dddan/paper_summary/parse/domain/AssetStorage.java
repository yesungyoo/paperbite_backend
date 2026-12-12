package dddan.paper_summary.parse.domain;

import dddan.paper_summary.parse.domain.error.DomainException;
import dddan.paper_summary.parse.domain.model.AssetType;

/**
 * 추출된 자산(이미지, CSV 등)을 저장하는 포트
 * 예: GCS, 로컬 파일시스템 등
 */
public interface AssetStorage {

	/**
	 * 바이트 배열을 저장하고, 접근 가능한 경로나 URL을 반환한다
	 * @param bytes    저장할 데이터
	 * @param type     자산 종류 (저장 경로 형식 결정)
	 * @param paperKey 논문 저장 키 (paperId 또는 요청별 UUID)
	 * @param index    같은 종류 안에서의 순번 (1부터)
	 * @return 저장된 리소스의 접근 경로/URL
	 * @throws DomainException 저장 실패 시
	 */
	String store(byte[] bytes, AssetType type, String paperKey, int index) throws DomainException;
}