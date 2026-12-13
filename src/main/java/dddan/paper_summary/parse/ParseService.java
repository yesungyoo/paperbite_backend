package dddan.paper_summary.parse;

import dddan.paper_summary.parse.domain.*;
import dddan.paper_summary.common.error.DomainException;
import dddan.paper_summary.parse.domain.model.*;
import dddan.paper_summary.parse.domain.layout.CaptionKind;
import dddan.paper_summary.parse.domain.layout.DocumentLayout;

import dddan.paper_summary.parse.domain.section.SectionOrderFiller;

import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.UnaryOperator;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * 논문 PDF 파싱을 담당하는 Application Service
 * policy:
 * - ParseService는 저장소 구현(GCS 등)을 몰라야 한다.
 * - 업로드는 AssetStorage(store)가 담당하고, 반환값은 objectName(papers/{key}/...)이다.
 * - PDF는 요청마다 한 번만 열고(PdfOpener), 모든 추출기가 같은 문서(PdfHandle)를 쓴 뒤 닫는다.
 * - 추출기 호출 중 예외는 종류와 관계없이 PARSE 실패로 반환한다. (손상·특이한 PDF에서 라이브러리가 던지는 런타임 예외 포함)
 * - 추출 이후 매핑 단계의 예외는 서버 오류(500)로 남겨 PDF 문제와 구분한다.
 * - 업로드 도중 실패하면 같은 키로 저장된 자산을 모두 지우고 STORAGE 실패로 반환한다.
 * - 추출 중간 파일은 요청별 작업 폴더에 쓰고, 업로드가 끝나면 삭제한다.
 * - AI 분석 등 후속 흐름은 상위 서비스(PaperAnalysisService)가 조율한다.
 */
@Service
@RequiredArgsConstructor
public class ParseService implements ParseUseCase {

	private static final Logger log = LoggerFactory.getLogger(ParseService.class);

	private final AssetStorage assetStorage;          // 포트만 사용
	private final PdfOpener pdfOpener;                // PDF 열기 (요청당 한 번)
	private final TextExtractor textExtractor;
	private final TableExtractor tableExtractor;
	private final FigureExtractor figureExtractor;
	private final SectionTextExtractor sectionTextExtractor;
	private final FormulaPageDetector formulaPageDetector; // 수식 페이지 탐지
	private final PageImageExtractor pageImageExtractor;   // 페이지 이미지 렌더링
	private final LayoutExtractor layoutExtractor;         // 줄 좌표·캡션·그래픽 객체 (표·그림 위치 찾기)

	@Override
	public ParseResult parse(PaperRef ref) {
		// 저장 키를 먼저 정해 로그에서 요청을 구분하는 데에도 쓴다 (paperId는 아직 채워지지 않음)
		String storageKey = resolveStorageKey(ref);

		// 요청별 작업 폴더 생성 (동시 요청끼리 중간 파일이 섞이지 않도록)
		Path workDir;
		try {
			workDir = Files.createTempDirectory("paperbite-parse-");
		} catch (IOException e) {
			log.error("[PARSE] key={} workDir create failed: {}", storageKey, e.getMessage(), e);
			return ParseResult.error(ref.getPaperId(), "WORKDIR_CREATE_FAILED: " + e.getMessage());
		}

		PaperRef workRef = ref.toBuilder()
			.storageKey(storageKey)
			.workDir(workDir.toString())
			.build();

		try {
			return doParse(workRef);
		} finally {
			// 업로드까지 끝났으므로 중간 파일(그림·페이지 PNG, 표 CSV) 삭제
			deleteRecursively(workDir);
		}
	}

	private ParseResult doParse(PaperRef ref) {
		String key = ref.getStorageKey();   // parse()에서 정한 저장 키 (로그 구분용으로도 사용)

		// 1) 추출 (추출기 호출 중 어떤 예외든 PARSE 실패, tablePath/imagePath는 우선 작업 폴더 경로)
		TextAsset text;
		List<SectionAsset> sections;
		List<TableAsset> tables;
		List<FigureAsset> figures;
		List<PageImageAsset> formulaPages;

		try (PdfHandle pdf = pdfOpener.open(ref)) {
			text = textExtractor.extract(pdf);
			// 레이아웃 (줄 좌표·글자 모양·캡션·그래픽 객체, 섹션 제목과 표·그림 위치를 찾는 데 사용)
			DocumentLayout layout = layoutExtractor.extract(pdf);
			log.info("[LAYOUT] key={} bodyEnd={} bodyCaptions: tables={}, figures={}",
				key,
				layout.bodyEnd().map(e -> "p" + e.pageNumber()).orElse("none"),
				layout.bodyCaptionCount(CaptionKind.TABLE),
				layout.bodyCaptionCount(CaptionKind.FIGURE));
			sections = sectionTextExtractor.extract(ref, text, layout);

			tables = tableExtractor.extract(pdf, layout);
			figures = figureExtractor.extract(pdf, layout);

			// 수식 페이지를 찾아 그 페이지만 렌더링
			Set<Integer> formulaPageNumbers = formulaPageDetector.detect(pdf);
			formulaPages = pageImageExtractor.render(pdf, formulaPageNumbers);

			log.info("[PARSE] key={} extracted: pages={}, sections={}, tables={}, figures={}, formulaPages={}",
				key,
				(text != null ? text.getPageCount() : -1),
				(sections != null ? sections.size() : 0),
				(tables != null ? tables.size() : 0),
				(figures != null ? figures.size() : 0),
				formulaPageNumbers
			);

		} catch (DomainException e) {
			log.error("[PARSE] key={} failed: {}", key, e.getMessage(), e);
			return ParseResult.error(ref.getPaperId(), e.getMessage());
		} catch (RuntimeException e) {
			// PDFBox·Tabula가 손상되거나 특이한 PDF에서 던지는 예외 (NPE, IllegalArgumentException 등)
			log.error("[PARSE] key={} unexpected extraction error", key, e);
			return ParseResult.error(ref.getPaperId(), "EXTRACTION_FAILED: " + e.getClass().getSimpleName());
		}

		// 2) 섹션 시작 페이지 로그 (섹션을 나눌 때 같은 규칙으로 함께 기록됨)
		//    여기부터는 우리 코드만 실행되므로 예외는 잡지 않고 서버 오류(500)로 둔다
		Map<Integer, Integer> startPageMap = (sections == null) ? Map.of()
			: sections.stream()
			.filter(s -> s.getStartPage() > 0)
			.collect(Collectors.toMap(SectionAsset::getSectionOrder, SectionAsset::getStartPage, (a, b) -> a));

		if (!startPageMap.isEmpty()) {
			String mapStr = startPageMap.entrySet().stream()
				.sorted(Map.Entry.comparingByKey())
				.map(e -> "sec" + e.getKey() + "->p" + e.getValue())
				.collect(Collectors.joining(", "));
			log.info("[MAP] key={} sectionStartPages: {}", key, mapStr);
		} else {
			log.warn("[MAP] key={} sectionStartPages: (empty)", key);
		}

		// 3) tables/figures에 sectionOrder 채우기 (섹션 시작 페이지의 자산은 본문 언급·캡션 위치로 결정)
		SectionOrderFiller.Result mapped = SectionOrderFiller.fill(sections, tables, figures);
		List<TableAsset> mappedTables = mapped.getTables();
		List<FigureAsset> mappedFigures = mapped.getFigures();
		log.info("[MAP] key={} assetSections: {}", key, assetSections(mappedTables, mappedFigures));

		// 4) 업로드 (실패하면 이 키로 저장된 자산을 전부 지우고 STORAGE 실패)
		String paperIdForStorage = key;
		log.info("[PARSE] key={} filename={}", key, ref.getFilename());

		List<TableAsset> uploadedTables;
		List<FigureAsset> uploadedFigures;
		List<PageImageAsset> uploadedFormulaPages;
		try {
			uploadedTables = uploadTables(ref, paperIdForStorage, mappedTables);
			uploadedFigures = uploadFigures(ref, paperIdForStorage, mappedFigures);
			uploadedFormulaPages = uploadFormulaPages(ref, paperIdForStorage, formulaPages);
		} catch (RuntimeException e) {   // 저장소 실패(DomainException), 작업 파일 읽기 실패(UncheckedIOException)
			log.error("[PARSE] key={} upload failed: {}", key, e.getMessage(), e);
			deleteStoredAssets(paperIdForStorage);
			return ParseResult.storageError(ref.getPaperId(), e.getMessage());
		}

		// 5) 최종 결과
		return ParseResult.success(
			ref.getPaperId(),
			paperIdForStorage,
			text,
			sections,
			uploadedTables,
			uploadedFigures,
			uploadedFormulaPages
		);
	}

	/** 캡션이 있는 자산의 소속 섹션 ("Table 1->sec4, Figure 2->sec3") */
	private static String assetSections(List<TableAsset> tables, List<FigureAsset> figures) {
		String joined = Stream.concat(
				tables.stream().filter(t -> t.getCaption() != null).map(t -> t.getCaption() + "->sec" + t.getSectionOrder()),
				figures.stream().filter(f -> f.getCaption() != null).map(f -> f.getCaption() + "->sec" + f.getSectionOrder()))
			.collect(Collectors.joining(", "));
		return joined.isEmpty() ? "(none)" : joined;
	}

	// =========================
	// Upload helpers (AssetStorage.store() only)
	// =========================

	private List<TableAsset> uploadTables(PaperRef ref, String paperIdForStorage, List<TableAsset> tables) {
		if (tables == null || tables.isEmpty()) return List.of();

		AtomicInteger seq = new AtomicInteger(1);

		return tables.stream().map(t -> {
			// CSV와 이미지는 같은 번호로 저장 (table-001.csv / table-001.png), 둘 중 없는 것은 null
			int index = seq.getAndIncrement();
			String storedPath = storeIfPresent(t.getTablePath(), path -> assetStorage.store(readBytes(path), AssetType.TABLE_CSV, paperIdForStorage, index));
			String storedImage = storeIfPresent(t.getImagePath(), path -> assetStorage.store(readBytes(path), AssetType.TABLE_PNG, paperIdForStorage, index));
			List<SubTableAsset> storedSubTables = t.getSubTables().stream()
				.map(child -> uploadSubTable(paperIdForStorage, index, child))
				.toList();

			return TableAsset.builder()
				.paperId(ref.getPaperId())
				.pageNumber(t.getPageNumber())
				.sectionOrder(t.getSectionOrder())
				.tablePath(storedPath)
				.imagePath(storedImage)
				.caption(t.getCaption())
				.region(t.getRegion())
				.subTables(storedSubTables)
				.build();
		}).toList();
	}

	/** 하위표 자산은 부모 표 번호 폴더 아래 라벨 폴더에 저장 (table-001/subtable-a/...) */
	private SubTableAsset uploadSubTable(String paperIdForStorage, int tableIndex, SubTableAsset child) {
		String label = child.label();
		return new SubTableAsset(label, child.description(), child.dataRegion(), child.descriptionRegion(),
			storeIfPresent(child.tablePath(), path -> assetStorage.storeSubTable(readBytes(path), AssetType.SUBTABLE_CSV, paperIdForStorage, tableIndex, label)),
			storeIfPresent(child.imagePath(), path -> assetStorage.storeSubTable(readBytes(path), AssetType.SUBTABLE_PNG, paperIdForStorage, tableIndex, label)),
			storeIfPresent(child.descriptionPath(), path -> assetStorage.storeSubTable(readBytes(path), AssetType.SUBTABLE_DESCRIPTION, paperIdForStorage, tableIndex, label)));
	}

	/** 로컬 경로가 있을 때만 저장하고 objectName을 돌려준다. 없으면 null */
	private static String storeIfPresent(String localPath, UnaryOperator<String> store) {
		return localPath == null || localPath.isBlank() ? null : store.apply(localPath);
	}

	private List<FigureAsset> uploadFigures(PaperRef ref, String paperIdForStorage, List<FigureAsset> figures) {
		if (figures == null || figures.isEmpty()) return List.of();

		AtomicInteger seq = new AtomicInteger(1);

		return figures.stream().map(f -> {
			String localPath = f.getImagePath();
			if (localPath == null || localPath.isBlank()) return f;

			byte[] bytes = readBytes(localPath);
			int index = seq.getAndIncrement();

			// 그림 추출기가 PNG로 저장하므로 FIGURE_PNG로 저장
			String storedPath = assetStorage.store(bytes, AssetType.FIGURE_PNG, paperIdForStorage, index);

			return FigureAsset.builder()
				.paperId(ref.getPaperId())
				.pageNumber(f.getPageNumber())
				.sectionOrder(f.getSectionOrder())
				.imagePath(storedPath)
				.caption(f.getCaption())
				.build();
		}).toList();
	}

	private List<PageImageAsset> uploadFormulaPages(PaperRef ref, String paperIdForStorage, List<PageImageAsset> pages) {
		if (pages == null || pages.isEmpty()) return List.of();

		return pages.stream().map(p -> {
			byte[] bytes = readBytes(p.getImagePath());

			// 페이지 이미지는 순번 대신 실제 페이지 번호로 저장 (page-005.png = 5페이지)
			String storedPath = assetStorage.store(bytes, AssetType.PAGE_PNG, paperIdForStorage, p.getPageNumber());

			return PageImageAsset.builder()
				.paperId(ref.getPaperId())
				.pageNumber(p.getPageNumber())
				.imagePath(storedPath)
				.build();
		}).toList();
	}

	/**
	 * 업로드 실패 시 이미 저장된 자산 정리. 정리 실패는 로그만 남긴다. (원래 실패를 가리지 않도록)
	 */
	private void deleteStoredAssets(String paperKey) {
		try {
			assetStorage.deleteAll(paperKey);
			log.info("[PARSE] key={} stored assets deleted after upload failure", paperKey);
		} catch (RuntimeException e) {
			log.warn("[PARSE] key={} cleanup failed: {}", paperKey, e.getMessage(), e);
		}
	}

	/**
	 * 저장 경로(papers/{key}/...)에 쓸 키
	 * - 서버가 정한 storageKey가 있으면 사용 (예: 분석 API의 analysisId)
	 * - 없으면 요청마다 UUID 생성
	 * - 클라이언트가 보낸 paperId는 쓰지 않음 (다른 논문 자산 덮어쓰기·이전 파일 잔존 방지)
	 *   TODO: Paper 엔티티 도입 후 서버가 발급한 ID로 대체
	 */
	private String resolveStorageKey(PaperRef ref) {
		if (ref.getStorageKey() != null && !ref.getStorageKey().isBlank()) {
			return ref.getStorageKey();
		}
		return UUID.randomUUID().toString();
	}

	private byte[] readBytes(String localPath) {
		try {
			return Files.readAllBytes(Path.of(localPath));
		} catch (IOException e) {
			throw new UncheckedIOException("Failed to read local file: " + localPath, e);
		}
	}

	/**
	 * 작업 폴더를 하위 파일까지 삭제한다. 실패해도 파싱 결과에는 영향 없이 경고만 남긴다.
	 */
	private void deleteRecursively(Path dir) {
		if (dir == null || !Files.exists(dir)) return;

		try (Stream<Path> paths = Files.walk(dir)) {
			paths.sorted(Comparator.reverseOrder())   // 파일 먼저, 폴더는 나중에
				.forEach(p -> {
					try {
						Files.deleteIfExists(p);
					} catch (IOException e) {
						log.warn("[PARSE] temp file delete failed: {}", p, e);
					}
				});
		} catch (IOException e) {
			log.warn("[PARSE] workDir cleanup failed: {}", dir, e);
		}
	}
}