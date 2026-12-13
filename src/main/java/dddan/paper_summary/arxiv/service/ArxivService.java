package dddan.paper_summary.arxiv.service;

import dddan.paper_summary.analysis.PaperAnalysisService;
import dddan.paper_summary.arxiv.config.ArxivProperties;
import dddan.paper_summary.arxiv.dto.ArxivPaperDto;
import dddan.paper_summary.arxiv.service.ArxivException.Reason;
import dddan.paper_summary.parse.domain.model.PaperRef;

import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestTemplate;
import org.springframework.web.util.UriComponentsBuilder;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

/**
 * arXiv 논문 검색·업로드 서비스
 * - 검색: 제목으로 arXiv API 조회
 * - 업로드: 논문 URL → ID 추출 → 메타데이터 조회 → PDF 임시 다운로드 → 분석(파싱 + AI) → 임시 파일 삭제
 * - 실패는 ArxivException(실패 종류)으로 던지고, HTTP 응답으로의 변환은 컨트롤러가 담당한다.
 */
@Slf4j
@Service
public class ArxivService {

	private final RestTemplate restTemplate;
	private final PdfDownloadService pdfDownloadService;
	private final PaperAnalysisService paperAnalysisService;
	private final ArxivProperties properties;

	public ArxivService(RestTemplate arxivRestTemplate,
		PdfDownloadService pdfDownloadService,
		PaperAnalysisService paperAnalysisService,
		ArxivProperties properties) {
		this.restTemplate = arxivRestTemplate;
		this.pdfDownloadService = pdfDownloadService;
		this.paperAnalysisService = paperAnalysisService;
		this.properties = properties;
	}

	/**
	 * 제목 기반 논문 검색 (최대 5개)
	 */
	public List<ArxivPaperDto> search(String query) {
		URI uri = UriComponentsBuilder
			.fromUriString(properties.apiUrl())
			.queryParam("search_query", "ti:\"" + query.trim() + "\"")
			.queryParam("start", 0)
			.queryParam("max_results", 5)
			.queryParam("sortBy", "relevance")
			.queryParam("sortOrder", "descending")
			.build()
			.encode()
			.toUri();

		return parse(request(uri));
	}

	/**
	 * 논문 URL → 메타데이터 조회 → PDF 임시 다운로드 → 분석(파싱 + AI)
	 * - PDF는 임시 파일로 받고 분석이 끝나면 삭제한다.
	 * - 파싱 실패 여부 판단과 응답 변환은 컨트롤러가 담당한다.
	 */
	public UploadResult uploadPaperFromUrl(String url) {
		String arxivId = ArxivIdExtractor.extract(url)
			.orElseThrow(() -> new ArxivException(Reason.INVALID_URL, "invalid arXiv url: " + url));

		URI uri = UriComponentsBuilder
			.fromUriString(properties.apiUrl())
			.queryParam("id_list", arxivId)
			.build()
			.encode()
			.toUri();

		List<ArxivPaperDto> papers = parse(request(uri));
		if (papers.isEmpty()) {
			throw new ArxivException(Reason.NOT_FOUND, "paper not found: " + arxivId);
		}

		ArxivPaperDto paper = papers.getFirst();

		Path tempPdf;
		try {
			tempPdf = Files.createTempFile("paperbite-arxiv-", ".pdf");
		} catch (IOException e) {
			throw new UncheckedIOException(e);
		}

		try {
			pdfDownloadService.download(paper.getPdfUrl(), tempPdf);

			PaperRef ref = PaperRef.builder()
				.filename(paper.getArxivId().replace('/', '_') + ".pdf")
				.localPath(tempPdf.toString())
				.inputStreamSupplier(() -> Files.newInputStream(tempPdf))
				.build();

			// 제목은 arXiv 메타데이터를 그대로 사용
			PaperAnalysisService.Result analysis = paperAnalysisService.analyze(ref, paper.getTitle());
			return new UploadResult(paper, analysis);

		} catch (PdfDownloadService.PdfTooLargeException e) {
			log.warn("[ARXIV] PDF too large: {} ({})", paper.getPdfUrl(), e.getMessage());
			throw new ArxivException(Reason.PDF_TOO_LARGE, e.getMessage(), e);

		} catch (IOException e) {
			log.warn("[ARXIV] PDF download failed: {}", paper.getPdfUrl(), e);
			throw new ArxivException(Reason.DOWNLOAD_FAILED, e.getMessage(), e);

		} finally {
			try {
				Files.deleteIfExists(tempPdf);
			} catch (IOException e) {
				log.warn("[ARXIV] temp pdf delete failed: {}", tempPdf, e);
			}
		}
	}

	/**
	 * arXiv 업로드 결과 (메타데이터 + 분석 결과)
	 */
	public record UploadResult(ArxivPaperDto paper, PaperAnalysisService.Result analysis) {}

	/** arXiv API 호출 (연결 실패·타임아웃·오류 응답은 UNAVAILABLE) */
	private String request(URI uri) {
		HttpHeaders headers = new HttpHeaders();
		headers.setAccept(List.of(MediaType.APPLICATION_ATOM_XML));

		try {
			ResponseEntity<String> response =
				restTemplate.exchange(uri, HttpMethod.GET, new HttpEntity<>(headers), String.class);
			return response.getBody() != null ? response.getBody() : "";
		} catch (RestClientException e) {
			log.warn("[ARXIV] request failed: {}", uri, e);
			throw new ArxivException(Reason.UNAVAILABLE, e.getMessage(), e);
		}
	}

	/** XML 해석 (XML 자체를 읽을 수 없으면 BAD_RESPONSE) */
	private List<ArxivPaperDto> parse(String xml) {
		try {
			return ArxivResponseParser.parse(xml);
		} catch (IllegalArgumentException e) {
			log.warn("[ARXIV] bad response: {}", e.getMessage());
			throw new ArxivException(Reason.BAD_RESPONSE, e.getMessage(), e);
		}
	}
}