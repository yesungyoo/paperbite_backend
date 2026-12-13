package dddan.paper_summary.parse.infra;

import dddan.paper_summary.common.error.DomainException;
import dddan.paper_summary.parse.domain.model.PaperRef;
import org.apache.pdfbox.pdmodel.PDDocument;
import technology.tabula.ObjectExtractor;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

/**
 * PDFBox + Tabula 사용 시 공통으로 필요한 유틸리티 클래스
 * - PDF 파일 존재 여부 검증
 * - PDDocument 로드
 * - Tabula ObjectExtractor 생성
 * - 추출 중간 파일을 쓸 작업 폴더 경로 생성
 */

public final class PdfboxCommon {
	private PdfboxCommon() {}

	/**
	 * PaperRef에 저장된 로컬 PDF 경로를 검증하고
	 * 실제 존재하는 PDF 파일(File)을 반환한다.
	 *
	 * @param ref 논문 참조 정보 (로컬 경로 포함)
	 * @return 존재가 보장된 PDF File 객체
	 * @throws DomainException 로컬 경로가 없거나 파일이 존재하지 않을 경우
	 */

	public static File requireExistingPdf(PaperRef ref) throws DomainException {
		String path = ref.getLocalPath();
		if (path == null || path.isBlank()) {
			throw new DomainException("LOCAL_PATH_EMPTY for paper=" + ref.getPaperId());
		}
		File f = new File(path);
		if (!f.exists()) {
			throw new DomainException("PDF_NOT_FOUND: " + path);
		}
		return f;
	}

	public static PDDocument open(File pdf) throws IOException {
		return PDDocument.load(pdf);
	}

	/**
	 * Tabula를 이용한 표 추출을 위해 ObjectExtractor를 생성한다.
	 *
	 * @param doc 이미 로드된 PDDocument
	 * @return Tabula ObjectExtractor
	 */
	public static ObjectExtractor extractor(PDDocument doc) {
		return new ObjectExtractor(doc);
	}

	/**
	 * 추출 중간 파일(그림·페이지 PNG, 표 CSV)을 저장할 폴더를 만들고 경로를 반환한다.
	 * - 요청별 작업 폴더(ref.workDir) 아래 subDir을 사용한다. (ParseService가 생성·삭제)
	 * - 작업 폴더가 지정되지 않으면 실패로 처리한다. (프로젝트 폴더에 파일이 남지 않도록)
	 *
	 * @param ref    논문 참조 정보
	 * @param subDir 하위 폴더 이름 (예: "figures", "tables", "pages")
	 * @return 생성이 보장된 폴더 경로
	 * @throws DomainException 작업 폴더가 없거나 폴더 생성 실패 시
	 */
	public static Path workDir(PaperRef ref, String subDir) throws DomainException {
		if (ref.getWorkDir() == null || ref.getWorkDir().isBlank()) {
			throw new DomainException("WORK_DIR_MISSING: 작업 폴더가 지정되지 않음");
		}
		Path dir = Path.of(ref.getWorkDir(), subDir);

		try {
			Files.createDirectories(dir);
		} catch (IOException e) {
			throw new DomainException("MKDIR_FAILED: " + dir, e);
		}
		return dir;
	}
}