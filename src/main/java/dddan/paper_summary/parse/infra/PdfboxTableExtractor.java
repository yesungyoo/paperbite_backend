package dddan.paper_summary.parse.infra;

import dddan.paper_summary.parse.domain.PdfHandle;
import dddan.paper_summary.parse.domain.TableExtractor;
import dddan.paper_summary.common.error.DomainException;
import dddan.paper_summary.parse.domain.layout.Box;
import dddan.paper_summary.parse.domain.layout.Caption;
import dddan.paper_summary.parse.domain.layout.CaptionKind;
import dddan.paper_summary.parse.domain.layout.DocumentLayout;
import dddan.paper_summary.parse.domain.layout.PageLayout;
import dddan.paper_summary.parse.domain.layout.TableRegionFinder;
import dddan.paper_summary.parse.domain.model.PaperRef;
import dddan.paper_summary.parse.domain.model.TableAsset;
import dddan.paper_summary.parse.domain.model.TableRegion;

import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.rendering.ImageType;
import org.apache.pdfbox.rendering.PDFRenderer;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import lombok.extern.slf4j.Slf4j;
import technology.tabula.ObjectExtractor;
import technology.tabula.Page;
import technology.tabula.PageIterator;
import technology.tabula.Table;
import technology.tabula.Rectangle;
import technology.tabula.detectors.NurminenDetectionAlgorithm;
import technology.tabula.extractors.BasicExtractionAlgorithm;
import technology.tabula.extractors.SpreadsheetExtractionAlgorithm;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * 표 추출
 * - 본문의 표 캡션마다 표 영역을 찾아(TableRegionFinder) 그 안에서만 Tabula로 CSV를 만들고,
 *   렌더링한 페이지에서 표 이미지를 잘라낸다. CSV는 AI 요청에, 이미지는 응답에 쓴다.
 * - 영역 안에서는 글자 위치로 칸을 나누는 Basic 추출을 쓴다. (세로선 없는 표도 칸이 나뉨)
 * - 표 캡션을 하나도 찾지 못한 문서는 기존 방식(페이지 전체에서 표 영역 탐지)을 본문 페이지에만 적용한다.
 */
@Slf4j
@Component
public class PdfboxTableExtractor implements TableExtractor {

	@Value("${parse.page-image.dpi:150}")
	private float dpi = 150;   // 스프링 밖(테스트)에서 생성해도 기본값 사용

	@Override
	public List<TableAsset> extract(PdfHandle pdf, DocumentLayout layout) throws DomainException {
		PaperRef ref = pdf.ref();
		PDDocument doc = PdfboxHandle.document(pdf);
		Path baseDir = PdfboxCommon.workDir(ref, "tables");

		List<Caption> captions = layout.bodyCaptions().stream()
			.filter(c -> c.kind() == CaptionKind.TABLE)
			.toList();

		// ObjectExtractor.close()는 문서까지 닫으므로 닫지 않는다 (문서는 ParseService가 닫음)
		ObjectExtractor oe = new ObjectExtractor(doc);

		try {
			return captions.isEmpty()
				? detectTables(oe, layout, ref, baseDir)
				: extractCaptionedTables(oe, doc, layout, captions, ref, baseDir);
		} catch (IOException e) {
			throw new DomainException(
				"PDF_TABLE_READ_FAILED for paperId=" + ref.getPaperId() + ": " + e.getMessage(), e
			);
		}
	}

	/** 캡션마다 표 영역을 찾아 CSV와 이미지를 저장. 영역을 못 찾았거나 CSV가 비면 건너뛴다. */
	private List<TableAsset> extractCaptionedTables(ObjectExtractor oe, PDDocument doc, DocumentLayout layout,
		List<Caption> captions, PaperRef ref, Path baseDir) throws IOException {

		Map<Integer, PageLayout> pages = layout.pages().stream()
			.collect(Collectors.toMap(PageLayout::pageNumber, Function.identity()));
		TableRegionFinder.Side side = TableRegionFinder.dominantSide(layout);
		BasicExtractionAlgorithm basic = new BasicExtractionAlgorithm();
		PDFRenderer renderer = new PDFRenderer(doc);
		float scale = dpi / 72f;

		List<TableAsset> results = new ArrayList<>();
		int renderedPage = -1;
		BufferedImage pageImage = null;
		int seq = 1;

		for (Caption caption : captions) {   // 문서 순서라 같은 페이지는 한 번만 렌더링
			PageLayout pageLayout = pages.get(caption.pageNumber());
			log.info(
				"[TABLE-START] caption={} page={} side={} detail={}",
				caption.name(),
				caption.pageNumber(),
				side,
				caption
			);
			if (pageLayout == null) {
				log.warn("[TABLE-FAIL] caption={} reason=PAGE_NOT_FOUND",
					caption.name());
				continue;
			}
			Optional<Box> found = TableRegionFinder.find(
				pageLayout, caption, side
			);
			if (found.isEmpty()) {
				log.warn("[TABLE-FAIL] caption={} reason=REGION_NOT_FOUND",
					caption.name());
				continue;
			}
			Box region = found.get();
			log.info("[TABLE-REGION] caption={} region={}",
				caption.name(), region);

			// 1) 영역 안에서만 CSV
			Page area = oe.extract(caption.pageNumber())
				.getArea(region.top(), region.x0(), region.bottom(), region.x1());
			Table table = basic.extract(area).stream()
				.max(Comparator.comparingDouble(Rectangle::getArea))
				.orElse(null);
			String csv = table == null ? null : TabulaMapper.toCSV(table);
			if (!hasAnyMeaningfulCell(csv)) {
				log.warn(
					"[TABLE-FAIL] caption={} reason=INVALID_CSV csvLength={} csv={}",
					caption.name(),
					csv == null ? 0 : csv.length(),
					csv
				);
				continue;
			}
			log.info("[TABLE-CSV-SUCCESS] caption={} csvLength={}",
				caption.name(), csv.length());

			Path csvPath = baseDir.resolve("p" + caption.pageNumber() + "_t" + seq + ".csv");
			Files.writeString(csvPath, csv, StandardCharsets.UTF_8);

			// 2) 같은 영역을 이미지로
			if (renderedPage != caption.pageNumber()) {
				pageImage = renderer.renderImageWithDPI(caption.pageNumber() - 1, dpi, ImageType.RGB);
				renderedPage = caption.pageNumber();
			}
			String imagePath = null;
			BufferedImage cropped =
				PdfboxCommon.crop(pageImage, region, scale);

			if (cropped != null) {

				log.info(
					"[TABLE-CROP] caption={} width={} height={} region={}",
					caption.name(),
					cropped.getWidth(),
					cropped.getHeight(),
					region
				);

				Path pngPath = baseDir.resolve(
					"p" + caption.pageNumber() + "_t" + seq + ".png"
				);
				ImageIO.write(cropped, "png", pngPath.toFile());
				imagePath = pngPath.toString();

			} else {
				log.warn(
					"[TABLE-CROP-FAIL] caption={} region={}",
					caption.name(),
					region
				);
			}
			seq++;

			results.add(TableAsset.builder()
				.paperId(ref.getPaperId())
				.pageNumber(caption.pageNumber())
				.sectionOrder(0)
				.tablePath(csvPath.toString())
				.imagePath(imagePath)
				.caption(caption.name())
				.region(TableRegion.builder()
					.x(region.x0())
					.y(region.top())
					.width(region.width())
					.height(region.height())
					.build())
				.build());
		}
		return results;
	}

	/**
	 * 캡션이 없는 문서: 페이지마다 Nurminen으로 표가 있을 만한 영역을 찾고 Spreadsheet(선 기반)로 추출 (본문 페이지만)
	 */
	private List<TableAsset> detectTables(ObjectExtractor oe, DocumentLayout layout, PaperRef ref, Path baseDir)
		throws IOException {

		SpreadsheetExtractionAlgorithm sea = new SpreadsheetExtractionAlgorithm();
		NurminenDetectionAlgorithm detector = new NurminenDetectionAlgorithm();
		List<TableAsset> results = new ArrayList<>();
		int pageIdx = 1;
		int tableIdx = 1;

		PageIterator it = oe.extract();
		while (it.hasNext()) {
			Page page = it.next();
			if (!layout.isInBody(pageIdx, 0)) {
				pageIdx++;
				continue;
			}

			List<Rectangle> areas = detector.detect(page);
			for (Rectangle area : areas == null ? List.<Rectangle>of() : areas) {
				List<Table> tables = sea.extract(page.getArea(area));
				if (tables == null || tables.isEmpty()) continue;

				for (Table t : dedupByRegion(tables)) {
					String csv = TabulaMapper.toCSV(t);
					if (!hasAnyMeaningfulCell(csv)) continue;

					Path filePath = baseDir.resolve("p" + pageIdx + "_t" + (tableIdx++) + ".csv");
					Files.writeString(filePath, csv, StandardCharsets.UTF_8);

					results.add(TableAsset.builder()
						.paperId(ref.getPaperId())
						.pageNumber(pageIdx)
						.sectionOrder(0)
						.tablePath(filePath.toString())
						.region(TableRegion.builder()
							.x((float) area.getLeft())
							.y((float) area.getTop())
							.width((float) area.getWidth())
							.height((float) area.getHeight())
							.build())
						.build());
				}
			}
			pageIdx++;
		}
		return results;
	}

	/**
	 * 같은 영역(region)을 여러 번 반환하는 Tabula 중복 제거.
	 */
	private static List<Table> dedupByRegion(List<Table> tables) {
		record Key(int x, int y, int w, int h) {}
		Set<Key> seen = new HashSet<>();
		List<Table> out = new ArrayList<>();

		for (Table t : tables) {
			Key k = new Key(
				Math.round((float) t.getX()),
				Math.round((float) t.getY()),
				Math.round((float) t.getWidth()),
				Math.round((float) t.getHeight())
			);
			if (seen.add(k)) out.add(t);
		}
		return out;
	}

	/**
	 * “완전 빈/무의미”만 방지하는 최소 안전장치
	 */
	private static boolean hasAnyMeaningfulCell(String csv) {
		if (csv == null) return false;
		String s = csv.trim();
		if (s.isEmpty()) return false;

		String stripped = s.replace(",", "")
			.replace("\"", "")
			.replace("\n", "")
			.replace("\r", "")
			.trim();

		return stripped.length() >= 10;
	}
}
