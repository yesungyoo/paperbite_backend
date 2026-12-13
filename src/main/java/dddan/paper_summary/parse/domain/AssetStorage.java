package dddan.paper_summary.parse.domain;

import dddan.paper_summary.common.error.DomainException;
import dddan.paper_summary.parse.domain.model.AssetType;

/**
 * 추출된 자산(이미지, CSV 등)을 저장하는 포트
 * 계약:
 * - 저장 위치는 AssetType이 정한다. (objectPath, 하위표는 subTablePath)
 * - 반환값은 구현체와 관계없이 objectName(papers/{paperKey}/...)이다.
 *   (URL이나 서버 절대 경로를 반환하지 않는다. 공개 URL이 필요하면 응답을 만드는 쪽에서 변환한다)
 */
public interface AssetStorage {

	/**
	 * @param bytes    저장할 데이터
	 * @param type     자산 종류 (저장 경로·Content-Type 결정)
	 * @param paperKey 논문 저장 키 (서버가 정한 키)
	 * @param index    같은 종류 안에서의 순번 (페이지 이미지는 페이지 번호)
	 * @return objectName (예: papers/{paperKey}/figures/figure-001.png)
	 * @throws DomainException 저장 실패 시
	 */
	String store(byte[] bytes, AssetType type, String paperKey, int index) throws DomainException;

	/**
	 * 하위표 자산 저장
	 * @param type       SUBTABLE_CSV, SUBTABLE_PNG, SUBTABLE_DESCRIPTION
	 * @param tableIndex 부모 표 순번
	 * @param label      하위표 라벨 (a~z)
	 * @return objectName (예: papers/{paperKey}/tables/table-002/subtable-a/table.csv)
	 * @throws DomainException 저장 실패 시
	 */
	String storeSubTable(byte[] bytes, AssetType type, String paperKey, int tableIndex, String label)
		throws DomainException;

	/**
	 * 논문 저장 키 아래(papers/{paperKey}/)의 자산을 모두 삭제한다.
	 * - 업로드 도중 실패했을 때 이미 저장된 자산을 정리하는 용도
	 * - 지울 자산이 없으면 아무것도 하지 않는다.
	 * @throws DomainException 삭제 실패 시
	 */
	void deleteAll(String paperKey) throws DomainException;
}
