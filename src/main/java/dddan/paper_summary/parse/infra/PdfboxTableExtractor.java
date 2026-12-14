package dddan.paper_summary.parse.infra;

import dddan.paper_summary.parse.domain.PdfHandle;
import dddan.paper_summary.parse.domain.TableExtractor;
import dddan.paper_summary.common.error.DomainException;
import dddan.paper_summary.parse.domain.layout.BodyLinePositions;
import dddan.paper_summary.parse.domain.layout.Box;
import dddan.paper_summary.parse.domain.layout.Caption;
import dddan.paper_summary.parse.domain.layout.CaptionKind;
import dddan.paper_summary.parse.domain.layout.DocumentLayout;
import dddan.paper_summary.parse.domain.layout.PageLayout;
import dddan.paper_summary.parse.domain.layout.TableRegionFinder;
import dddan.paper_summary.parse.domain.layout.TableRegionFinder.CompositeRegion;
import dddan.paper_summary.parse.domain.layout.TableRegionFinder.SubTableRegion;
import dddan.paper_summary.parse.domain.model.PaperRef;
import dddan.paper_summary.parse.domain.model.SubTableAsset;
import dddan.paper_summary.parse.domain.model.TableAsset;
import dddan.paper_summary.parse.domain.model.TableRegion;
import lombok.extern.slf4j.Slf4j;

import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.rendering.ImageType;
import org.apache.pdfbox.rendering.PDFRenderer;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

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
 * - (a)(b)… 하위표로 된 표는 하위표마다 CSV·이미지·설명을 따로 저장한다.
 * - CSV를 못 만든 표도 이미지가 있으면 남긴다. (AI 요청에서는 빠지고 응답에만 나감)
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

	/**
	 * 캡션마다 표 영역을 찾아 CSV와 이미지를 저장한다.
	 * - CSV 추출이나 페이지 렌더링이 실패해도 남은 자산(CSV 또는 이미지)은 저장한다.
	 * - 영역을 못 찾았거나 저장한 자산이 하나도 없으면 건너뛴다.
	 */
	private List<TableAsset> extractCaptionedTables(ObjectExtractor oe, PDDocument doc, DocumentLayout layout,
		List<Caption> captions, PaperRef ref, Path baseDir) throws IOException {

		Map<Integer, PageLayout> pages = layout.pages().stream()
			.collect(Collectors.toMap(PageLayout::pageNumber, Function.identity()));
		TableRegionFinder.Side side = TableRegionFinder.dominantSide(layout);
		BodyLinePositions body = BodyLinePositions.of(layout);
		BasicExtractionAlgorithm basic = new BasicExtractionAlgorithm();
		PDFRenderer renderer = new PDFRenderer(doc);
		float scale = dpi / 72f;

		List<TableAsset> results = new ArrayList<>();
		int renderedPage = -1;
		BufferedImage pageImage = null;
		int seq = 1;

		for (Caption caption : captions) {   // 문서 순서라 같은 페이지는 한 번만 렌더링
			PageLayout pageLayout = pages.get(caption.pageNumber());
			if (pageLayout == null) continue;
			Optional<CompositeRegion> found = TableRegionFinder.findDetailed(pageLayout, caption, side, body);
			if (found.isEmpty()) continue;
			Box region = found.get().region();
			String name = "p" + caption.pageNumber() + "_t" + seq;

			// CSV
			String csvPath = null;
			String csv = null;
			try {
				csv = extractParentCsv(oe, basic, caption, region);
			} catch (RuntimeException e) {
				log.warn("[TABLE-CSV-FAIL] caption={}", caption.name(), e);
			}
			if (hasAnyMeaningfulCell(csv)) {
				Path path = baseDir.resolve(name + ".csv");
				Files.writeString(path, csv, StandardCharsets.UTF_8);
				csvPath = path.toString();
			}

			// 이미지 (렌더링이 실패한 페이지에 앞 페이지 이미지를 쓰지 않도록 먼저 비운다)
			if (renderedPage != caption.pageNumber()) {
				renderedPage = caption.pageNumber();
				pageImage = null;
				try {
					pageImage = renderPage(renderer, caption.pageNumber());
				} catch (IOException | RuntimeException e) {
					log.warn("[TABLE-RENDER-FAIL] page={}", caption.pageNumber(), e);
				}
			}
			String imagePath = saveCrop(pageImage, region, scale, baseDir.resolve(name + ".png"), caption.name());

			// 하위표
			List<SubTableAsset> subTables = new ArrayList<>();
			for (SubTableRegion panel : found.get().subTables()) {
				subTables.add(extractSubTable(oe, basic, caption, panel, pageImage, scale, baseDir.resolve(name)));
			}

			boolean childAvailable = subTables.stream().anyMatch(c -> c.tablePath() != null || c.imagePath() != null);
			log.debug("[TABLE-ASSETS] caption={} csv={} png={} subTables={}",
				caption.name(), csvPath != null, imagePath != null, subTables.size());
			if (csvPath == null && imagePath == null && !childAvailable) continue;
			seq++;

			results.add(TableAsset.builder()
				.paperId(ref.getPaperId())
				.pageNumber(caption.pageNumber())
				.sectionOrder(0)
				.tablePath(csvPath)
				.imagePath(imagePath)
				.caption(caption.name())
				.subTables(List.copyOf(subTables))
				.region(toRegion(region))
				.build());
		}
		return results;
	}

	/**
	 * 하위표 하나의 CSV·이미지·설명을 부모 표 폴더 아래 subtable-{라벨}/ 에 저장한다.
	 * - 하위표 CSV는 안쪽의 완전히 빈 열만 뺀다. (칸 값은 고치지 않음)
	 * - CSV 추출이 실패해도 이미지와 설명은 저장한다.
	 */
	private SubTableAsset extractSubTable(ObjectExtractor oe, BasicExtractionAlgorithm basic, Caption caption,
		SubTableRegion panel, BufferedImage pageImage, float scale, Path tableDir) throws IOException {

		Path dir = Files.createDirectories(tableDir.resolve("subtable-" + panel.label()));
		Box data = panel.dataRegion();

		String csvPath = null;
		try {
			Page area = oe.extract(caption.pageNumber()).getArea(data.top(), data.x0(), data.bottom(), data.x1());
			Table table = largestTable(basic, area);
			if (table != null) {
				CsvStructure.Result quality = TabulaMapper.inspect(table, true);
				auditCsv(caption.name(), panel.label(), quality);
				if (quality.nonBlankCells() > 0) {
					String csv = quality.removedColumns().isEmpty()
						? TabulaMapper.toCSV(table)
						: CsvStructure.serialize(quality.rows());
					Path path = dir.resolve("table.csv");
					Files.writeString(path, csv, StandardCharsets.UTF_8);
					csvPath = path.toString();
				}
			}
		} catch (RuntimeException e) {
			log.warn("[TABLE-SUBTABLE-CSV-FAIL] caption={} label={}", caption.name(), panel.label(), e);
		}

		String imagePath = saveCrop(pageImage, data, scale, dir.resolve("table.png"), caption.name() + "/" + panel.label());
		Path descriptionPath = dir.resolve("description.txt");
		Files.writeString(descriptionPath, panel.description(), StandardCharsets.UTF_8);

		return new SubTableAsset(panel.label(), panel.description(), toRegion(data),
			toRegion(panel.descriptionRegion()), csvPath, imagePath, descriptionPath.toString());
	}

	/** 표 영역의 CSV (테스트에서 실패를 흉내 낼 수 있도록 package-private) */
	String extractParentCsv(ObjectExtractor oe, BasicExtractionAlgorithm basic, Caption caption, Box region) {
		Page area = oe.extract(caption.pageNumber()).getArea(region.top(), region.x0(), region.bottom(), region.x1());
		Table table = largestTable(basic, area);
		if (table == null) return null;
		auditCsv(caption.name(), "parent", TabulaMapper.inspect(table, false));
		return TabulaMapper.toCSV(table);
	}

	/** 페이지 렌더링 (테스트에서 실패를 흉내 낼 수 있도록 package-private) */
	BufferedImage renderPage(PDFRenderer renderer, int pageNumber) throws IOException {
		return renderer.renderImageWithDPI(pageNumber - 1, dpi, ImageType.RGB);
	}

	private static Table largestTable(BasicExtractionAlgorithm basic, Page area) {
		return basic.extract(area).stream()
			.max(Comparator.comparingDouble(Rectangle::getArea))
			.orElse(null);
	}

	/** 렌더링한 페이지에서 영역을 잘라 PNG로 저장. 실패하면 null */
	private static String saveCrop(BufferedImage page, Box region, float scale, Path path, String label)
		throws IOException {
		if (page == null) return null;
		BufferedImage cropped;
		try {
			cropped = PdfboxCommon.crop(page, region, scale);
		} catch (RuntimeException e) {
			log.warn("[TABLE-CROP-FAIL] caption={}", label, e);
			return null;
		}
		if (cropped == null) return null;
		return ImageIO.write(cropped, "png", path.toFile()) ? path.toString() : null;
	}

	/** CSV 구조 점검 결과를 남긴다. 칸 위치가 애매한 표는 WARN으로 표시해 사람이 확인하게 한다. */
	private static void auditCsv(String caption, String label, CsvStructure.Result q) {
		log.debug("[TABLE-CSV-QUALITY] caption={} label={} rows={} columns={} removedColumns={} labelOnlyRows={} emptyHeaderCells={} ragged={} nonBlankCells={}",
			caption, label, q.rows().size(), q.originalColumns(), q.removedColumns(), q.labelOnlyRows(),
			q.emptyHeaderCells(), q.ragged(), q.nonBlankCells());
		if (q.labelOnlyRows() > 0 || q.ragged()) {
			log.warn("[TABLE-CSV-REVIEW] caption={} label={} reason=STRUCTURAL_AMBIGUITY", caption, label);
		}
	}

	private static TableRegion toRegion(Box box) {
		return TableRegion.builder()
			.x(box.x0())
			.y(box.top())
			.width(box.width())
			.height(box.height())
			.build();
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
