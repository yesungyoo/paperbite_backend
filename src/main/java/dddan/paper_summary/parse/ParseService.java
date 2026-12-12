package dddan.paper_summary.parse;

import dddan.paper_summary.parse.domain.*;
import dddan.paper_summary.parse.domain.error.DomainException;
import dddan.paper_summary.parse.domain.model.*;

import dddan.paper_summary.parse.domain.section.SectionOrderFiller;
import dddan.paper_summary.parse.domain.section.SectionStartPageDetector;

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
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * 논문 PDF 파싱을 담당하는 Application Service
 * policy:
 * - ParseService는 저장소 구현(GCS 등)을 몰라야 한다.
 * - 업로드/경로 생성은 AssetStorage(store)가 담당한다.
 * - ParseResult에는 저장소가 반환한 경로가 들어간다(gcs: public URL, local: 저장 키 경로).
 * - 추출 중간 파일은 요청별 작업 폴더에 쓰고, 업로드가 끝나면 삭제한다.
 * - AI 분석 등 후속 흐름은 상위 서비스(PaperAnalysisService)가 조율한다.
 */
@Service
@RequiredArgsConstructor
public class ParseService implements ParseUseCase {

	private static final Logger log = LoggerFactory.getLogger(ParseService.class);

	private final AssetStorage assetStorage;          // 포트만 사용
	private final TextExtractor textExtractor;
	private final TableExtractor tableExtractor;
	private final FigureExtractor figureExtractor;
	private final SectionTextExtractor sectionTextExtractor;
	private final FormulaPageDetector formulaPageDetector; // 수식 페이지 탐지
	private final PageImageExtractor pageImageExtractor;   // 페이지 이미지 렌더링

	@Override
	public ParseResult parse(PaperRef ref) {
		// 요청별 작업 폴더 생성 (동시 요청끼리 중간 파일이 섞이지 않도록)
		Path workDir;
		try {
			workDir = Files.createTempDirectory("paperbite-parse-");
		} catch (IOException e) {
			log.error("[PARSE] paperId={} workDir create failed: {}", ref.getPaperId(), e.getMessage(), e);
			return ParseResult.error(ref.getPaperId(), "WORKDIR_CREATE_FAILED: " + e.getMessage());
		}

		PaperRef workRef = ref.toBuilder()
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
		try {
			// 1) 추출 (tablePath/imagePath는 우선 작업 폴더 경로)
			TextAsset text = textExtractor.extract(ref);
			List<SectionAsset> sections = sectionTextExtractor.extract(ref, text);
			List<TableAsset> tables = tableExtractor.extract(ref);
			List<FigureAsset> figures = figureExtractor.extract(ref);

			// 수식 페이지를 찾아 그 페이지만 렌더링
			Set<Integer> formulaPageNumbers = formulaPageDetector.detect(ref);
			List<PageImageAsset> formulaPages = pageImageExtractor.render(ref, formulaPageNumbers);

			log.info("[PARSE] paperId={} extracted: pages={}, sections={}, tables={}, figures={}, formulaPages={}",
				ref.getPaperId(),
				(text != null ? text.getPageCount() : -1),
				(sections != null ? sections.size() : 0),
				(tables != null ? tables.size() : 0),
				(figures != null ? figures.size() : 0),
				formulaPageNumbers
			);

			// 2) 섹션 시작 페이지 탐지
			Map<Integer, Integer> startPageMap = Map.of();
			if (text != null && text.getPageTexts() != null && !text.getPageTexts().isEmpty()
				&& sections != null && !sections.isEmpty()) {
				startPageMap = SectionStartPageDetector.detect(text.getPageTexts(), sections);
			}

			if (!startPageMap.isEmpty()) {
				String mapStr = startPageMap.entrySet().stream()
					.sorted(Map.Entry.comparingByKey())
					.map(e -> "sec" + e.getKey() + "->p" + e.getValue())
					.collect(Collectors.joining(", "));
				log.info("[MAP] paperId={} sectionStartPages: {}", ref.getPaperId(), mapStr);
			} else {
				log.warn("[MAP] paperId={} sectionStartPages: (empty)", ref.getPaperId());
			}

			// 3) tables/figures에 sectionOrder 채우기
			SectionOrderFiller.Result mapped = SectionOrderFiller.fill(startPageMap, tables, figures);
			List<TableAsset> mappedTables = mapped.getTables();
			List<FigureAsset> mappedFigures = mapped.getFigures();

			// ---- DEBUG: 매핑 결과 샘플 ----
			if (mappedTables != null && !mappedTables.isEmpty()) {
				mappedTables.stream().limit(5).forEach(t ->
					log.info("[MAP][TABLE] paperId={} page={} -> sectionOrder={} path={}",
						ref.getPaperId(), t.getPageNumber(), t.getSectionOrder(), safeTail(t.getTablePath()))
				);
			}
			if (mappedFigures != null && !mappedFigures.isEmpty()) {
				mappedFigures.stream().limit(5).forEach(f ->
					log.info("[MAP][FIG] paperId={} page={} -> sectionOrder={} path={}",
						ref.getPaperId(), f.getPageNumber(), f.getSectionOrder(), safeTail(f.getImagePath()))
				);
			}

			// 4) 업로드 후 저장소 경로로 치환 (저장/경로 생성은 assetStorage.store()가 담당)
			String paperIdForStorage = resolveStorageKey(ref); // 서버가 정한 키 또는 요청별 UUID
			log.info("[PARSE] paperId={} storageKey={}", ref.getPaperId(), paperIdForStorage);
			List<TableAsset> uploadedTables = uploadTables(ref, paperIdForStorage, mappedTables);
			List<FigureAsset> uploadedFigures = uploadFigures(ref, paperIdForStorage, mappedFigures);
			List<PageImageAsset> uploadedFormulaPages = uploadFormulaPages(ref, paperIdForStorage, formulaPages);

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

		} catch (DomainException e) {
			log.error("[PARSE] paperId={} failed: {}", ref.getPaperId(), e.getMessage(), e);
			return ParseResult.error(ref.getPaperId(), e.getMessage());
		}
	}

	// =========================
	// Upload helpers (AssetStorage.store() only)
	// =========================

	private List<TableAsset> uploadTables(PaperRef ref, String paperIdForStorage, List<TableAsset> tables) {
		if (tables == null || tables.isEmpty()) return List.of();

		AtomicInteger seq = new AtomicInteger(1);

		return tables.stream().map(t -> {
			String localPath = t.getTablePath();
			if (localPath == null || localPath.isBlank()) return t;

			byte[] bytes = readBytes(localPath);
			int index = seq.getAndIncrement();

			// 저장 경로는 저장소가 종류·키·순번으로 정함, store()는 접근 경로/URL 반환
			String storedPath = assetStorage.store(bytes, AssetType.TABLE_CSV, paperIdForStorage, index);

			return TableAsset.builder()
				.paperId(ref.getPaperId())
				.pageNumber(t.getPageNumber())
				.sectionOrder(t.getSectionOrder())
				.tablePath(storedPath)
				.region(t.getRegion())
				.build();
		}).toList();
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

	private static String safeTail(String path) {
		if (path == null) return "(null)";
		int max = 60;
		if (path.length() <= max) return path;
		return "..." + path.substring(path.length() - max);
	}
}