package dddan.paper_summary.parse.infra;

import dddan.paper_summary.parse.domain.PageImageExtractor;
import dddan.paper_summary.parse.domain.PdfHandle;
import dddan.paper_summary.common.error.DomainException;
import dddan.paper_summary.parse.domain.model.PageImageAsset;
import dddan.paper_summary.parse.domain.model.PaperRef;

import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.rendering.ImageType;
import org.apache.pdfbox.rendering.PDFRenderer;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;

/**
 * PDFBox로 PDF의 지정한 페이지를 PNG로 렌더링하는 인프라 구현체
 * - 렌더링 결과는 요청별 작업 폴더(pages/)에 저장하고, 업로드 후 ParseService가 삭제한다.
 * - 범위를 벗어난 페이지 번호는 건너뛴다.
 */
@Component
public class PdfboxPageImageExtractor implements PageImageExtractor {

	@Value("${parse.page-image.dpi:150}")
	private float dpi = 150;   // 스프링 밖(테스트)에서 생성해도 기본값 사용

	@Override
	public List<PageImageAsset> render(PdfHandle pdf, Set<Integer> pageNumbers) throws DomainException {
		if (pageNumbers == null || pageNumbers.isEmpty()) return List.of();

		PaperRef ref = pdf.ref();
		PDDocument doc = PdfboxHandle.document(pdf);
		Path outDir = PdfboxCommon.workDir(ref, "pages");

		try {
			PDFRenderer renderer = new PDFRenderer(doc);
			int pageCount = doc.getNumberOfPages();
			List<PageImageAsset> result = new ArrayList<>();

			for (int pageNumber : new TreeSet<>(pageNumbers)) {   // 페이지 순서대로
				if (pageNumber < 1 || pageNumber > pageCount) continue;

				BufferedImage image = renderer.renderImageWithDPI(pageNumber - 1, dpi, ImageType.RGB);
				Path outPath = outDir.resolve(String.format("page-%03d.png", pageNumber));
				ImageIO.write(image, "png", outPath.toFile());

				result.add(PageImageAsset.builder()
					.paperId(ref.getPaperId())
					.pageNumber(pageNumber)
					.imagePath(outPath.toString())
					.build());
			}

			return result;

		} catch (IOException e) {
			throw new DomainException("PDF 페이지 렌더링 실패: " + e.getMessage(), e);
		}
	}
}