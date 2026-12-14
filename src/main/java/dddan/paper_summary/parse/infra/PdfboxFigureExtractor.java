package dddan.paper_summary.parse.infra;

import dddan.paper_summary.parse.domain.FigureExtractor;
import dddan.paper_summary.parse.domain.PdfHandle;
import dddan.paper_summary.common.error.DomainException;
import dddan.paper_summary.parse.domain.layout.BodyLinePositions;
import dddan.paper_summary.parse.domain.layout.Box;
import dddan.paper_summary.parse.domain.layout.Caption;
import dddan.paper_summary.parse.domain.layout.CaptionKind;
import dddan.paper_summary.parse.domain.layout.DocumentLayout;
import dddan.paper_summary.parse.domain.layout.FigureRegionFinder;
import dddan.paper_summary.parse.domain.layout.PageHeader;
import dddan.paper_summary.parse.domain.layout.PageLayout;
import dddan.paper_summary.parse.domain.layout.TableRegionFinder;
import dddan.paper_summary.parse.domain.model.FigureAsset;
import dddan.paper_summary.parse.domain.model.PaperRef;

import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDResources;
import org.apache.pdfbox.pdmodel.graphics.PDXObject;
import org.apache.pdfbox.pdmodel.graphics.image.PDImageXObject;
import org.apache.pdfbox.rendering.ImageType;
import org.apache.pdfbox.rendering.PDFRenderer;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * 그림 추출
 * - 본문의 그림 캡션마다 캡션 위 그림 영역을 찾아(FigureRegionFinder), 렌더링한 페이지에서 잘라낸다.
 *   벡터로 그린 그림, 글 상자 그림, 이미지 여러 장으로 된 그림도 캡션 하나에 한 장으로 나온다.
 * - 페이지 머리말과 같은 페이지의 표 영역은 그림 영역에서 뺀다.
 * - 그림 캡션을 하나도 찾지 못한 문서는 페이지에 들어 있는 이미지 객체를 그대로 저장한다. (본문 페이지만)
 */
@Component
public class PdfboxFigureExtractor implements FigureExtractor {

	/** 캡션 없이 저장할 이미지의 최소 크기 (아이콘·로고 제외) */
	private static final int MIN_IMAGE_PX = 80;

	@Value("${parse.page-image.dpi:150}")
	private float dpi = 150;   // 스프링 밖(테스트)에서 생성해도 기본값 사용

	@Override
	public List<FigureAsset> extract(PdfHandle pdf, DocumentLayout layout) throws DomainException {
		PaperRef ref = pdf.ref();
		PDDocument doc = PdfboxHandle.document(pdf);
		Path outDir = PdfboxCommon.workDir(ref, "figures");

		List<Caption> captions = layout.bodyCaptions().stream()
			.filter(c -> c.kind() == CaptionKind.FIGURE)
			.toList();

		try {
			return captions.isEmpty()
				? extractEmbeddedImages(doc, layout, ref, outDir)
				: cropCaptionedFigures(doc, layout, captions, ref, outDir);
		} catch (IOException e) {
			throw new DomainException("PDF_FIGURE_EXTRACT_FAILED: " + e.getMessage(), e);
		}
	}

	/** 캡션마다 그림 영역을 잘라 저장. 영역을 찾지 못한 캡션은 건너뛴다. */
	private List<FigureAsset> cropCaptionedFigures(PDDocument doc, DocumentLayout layout, List<Caption> captions,
		PaperRef ref, Path outDir) throws IOException {

		Map<Integer, PageLayout> pages = layout.pages().stream()
			.collect(Collectors.toMap(PageLayout::pageNumber, Function.identity()));
		Map<Integer, Float> contentTops = PageHeader.contentTops(layout);
		TableRegionFinder.Side tableSide = TableRegionFinder.dominantSide(layout);
		BodyLinePositions body = BodyLinePositions.of(layout);
		Map<Integer, FigureRegionFinder.Hints> hints = new HashMap<>();
		PDFRenderer renderer = new PDFRenderer(doc);
		float scale = dpi / 72f;

		List<FigureAsset> results = new ArrayList<>();
		int renderedPage = -1;
		BufferedImage pageImage = null;
		int seq = 1;

		for (Caption caption : captions) {   // 문서 순서라 같은 페이지는 한 번만 렌더링
			PageLayout page = pages.get(caption.pageNumber());
			if (page == null) continue;
			FigureRegionFinder.Hints pageHints = hints.computeIfAbsent(page.pageNumber(),
				n -> hintsFor(page, contentTops.getOrDefault(n, 0f), tableSide, body));
			Optional<Box> region = FigureRegionFinder.find(page, caption, pageHints);
			if (region.isEmpty()) continue;

			if (renderedPage != caption.pageNumber()) {
				pageImage = renderer.renderImageWithDPI(caption.pageNumber() - 1, dpi, ImageType.RGB);
				renderedPage = caption.pageNumber();
			}
			BufferedImage cropped = PdfboxCommon.crop(pageImage, region.get(), scale);
			if (cropped == null) continue;

			Path filePath = outDir.resolve("p" + caption.pageNumber() + "_fig" + (seq++) + ".png");
			ImageIO.write(cropped, "png", filePath.toFile());

			results.add(FigureAsset.builder()
				.paperId(ref.getPaperId())
				.pageNumber(caption.pageNumber())
				.sectionOrder(0)
				.imagePath(filePath.toString())
				.caption(caption.name())
				.build());
		}
		return results;
	}

	/** 페이지 머리말 아래부터 찾고, 같은 페이지 표 영역은 그림에서 뺀다. */
	private static FigureRegionFinder.Hints hintsFor(PageLayout page, float contentTop, TableRegionFinder.Side side,
		BodyLinePositions body) {
		List<Box> tables = page.captions().stream()
			.filter(c -> c.kind() == CaptionKind.TABLE)
			.map(c -> TableRegionFinder.find(page, c, side, body))
			.flatMap(Optional::stream)
			.toList();
		return new FigureRegionFinder.Hints(contentTop, tables);
	}

	/** 캡션이 없는 문서: 본문 페이지의 이미지 객체를 그대로 저장 */
	private List<FigureAsset> extractEmbeddedImages(PDDocument doc, DocumentLayout layout, PaperRef ref, Path outDir)
		throws IOException {

		List<FigureAsset> results = new ArrayList<>();
		int pageIdx = 1;
		int imgIdx = 1;

		for (PDPage page : doc.getPages()) {
			PDResources resources = page.getResources();
			if (resources == null || !layout.isInBody(pageIdx, 0)) {
				pageIdx++;
				continue;
			}

			for (var name : resources.getXObjectNames()) {
				PDXObject xObject = resources.getXObject(name);
				if (!(xObject instanceof PDImageXObject image)) continue;

				BufferedImage bi = image.getImage();
				if (bi == null || bi.getWidth() < MIN_IMAGE_PX || bi.getHeight() < MIN_IMAGE_PX) continue;

				Path filePath = outDir.resolve("p" + pageIdx + "_img" + (imgIdx++) + ".png");
				ImageIO.write(bi, "png", filePath.toFile());

				results.add(FigureAsset.builder()
					.paperId(ref.getPaperId())
					.pageNumber(pageIdx)
					.sectionOrder(0)
					.imagePath(filePath.toString())
					.build());
			}
			pageIdx++;
		}
		return results;
	}
}
