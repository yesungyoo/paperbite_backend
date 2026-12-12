package dddan.paper_summary.arxiv.service;

import dddan.paper_summary.analysis.PaperAnalysisService;
import dddan.paper_summary.arxiv.dto.ArxivPaperDto;
import dddan.paper_summary.common.error.ApiException;
import dddan.paper_summary.parse.domain.model.PaperRef;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.*;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestTemplate;
import org.springframework.web.util.UriComponentsBuilder;
import org.w3c.dom.*;

import javax.xml.parsers.DocumentBuilder;
import javax.xml.parsers.DocumentBuilderFactory;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/**
 * arXiv 논문 검색·업로드 서비스
 * - 검색: 제목으로 arXiv API 조회
 * - 업로드: 논문 URL → 메타데이터 조회 → PDF 임시 다운로드 → 분석(파싱 + AI) → 임시 파일 삭제
 */
@Slf4j
@RequiredArgsConstructor
@Service
public class ArxivService {

	private static final String ATOM_NS = "http://www.w3.org/2005/Atom";

	private final RestTemplate restTemplate = new RestTemplate();
	private final PdfDownloadService pdfDownloadService;
	private final PaperAnalysisService paperAnalysisService;

	/**
	 * 제목 기반 논문 검색 (최대 5개)
	 */
	public String searchPapersByTitle(String query) {
		String encodedQuery = "ti:\"" + query.trim() + "\"";
		URI uri = UriComponentsBuilder
			.fromUriString("https://export.arxiv.org/api/query")
			.queryParam("search_query", encodedQuery)
			.queryParam("start", 0)
			.queryParam("max_results", 5)
			.queryParam("sortBy", "relevance")
			.queryParam("sortOrder", "descending")
			.build(false)
			.toUri();

		String body = restTemplate.getForObject(uri, String.class);
		return body == null ? "" : body;
	}

	/**
	 * 논문 XML → DTO 리스트 변환
	 */
	public List<ArxivPaperDto> parseArxivResponse(String xml) {
		List<ArxivPaperDto> papers = new ArrayList<>();

		try {
			DocumentBuilderFactory factory = DocumentBuilderFactory.newInstance();
			factory.setNamespaceAware(true);
			DocumentBuilder builder = factory.newDocumentBuilder();
			Document doc = builder.parse(new ByteArrayInputStream(xml.getBytes(StandardCharsets.UTF_8)));

			NodeList entries = doc.getElementsByTagName("entry");

			for (int i = 0; i < entries.getLength(); i++) {
				Element entry = (Element) entries.item(i);

				String title = getText(entry, "title");
				String summary = getText(entry, "summary");
				String published = getText(entry, "published");
				String updated = getText(entry, "updated");

				NodeList authorNodes = entry.getElementsByTagName("author");
				List<String> authorsList = new ArrayList<>();
				for (int j = 0; j < authorNodes.getLength(); j++) {
					Element author = (Element) authorNodes.item(j);
					authorsList.add(getText(author, "name"));
				}

				String idUrl = getText(entry, "id").trim().replace("http://", "https://");
				String arxivId = extractIdFromUrl(idUrl).trim();

				// pdfUrl
				String pdfUrl = null;
				NodeList links = entry.getElementsByTagName("link");
				for (int j = 0; j < links.getLength(); j++) {
					Element link = (Element) links.item(j);
					if ("application/pdf".equals(link.getAttribute("type"))) {
						pdfUrl = link.getAttribute("href");
						break;
					}
				}

				if (pdfUrl == null || pdfUrl.isBlank()) {
					pdfUrl = "https://arxiv.org/pdf/" + arxivId + ".pdf";
				} else {
					pdfUrl = pdfUrl.replace("http://", "https://");
					if (!pdfUrl.endsWith(".pdf")) pdfUrl += ".pdf";
				}

				papers.add(new ArxivPaperDto(
					arxivId, title.trim(), summary.trim(), published, updated,
					authorsList, idUrl, pdfUrl
				));
			}

		} catch (Exception e) {
			log.error("[ERROR] Failed to parse arXiv XML", e);
		}

		return papers;
	}

	/**
	 * 논문 URL → 메타데이터 조회 → PDF 임시 다운로드 → 분석(파싱 + AI)
	 * - PDF는 임시 파일로 받고 분석이 끝나면 삭제한다.
	 * - 파싱 실패 여부 판단과 응답 변환은 컨트롤러가 담당한다.
	 */
	public UploadResult uploadPaperFromUrl(String url) {
		String xml = fetchPaperByUrl(url);
		List<ArxivPaperDto> papers = parseArxivResponse(xml);

		if (papers.isEmpty()) {
			throw new ApiException(HttpStatus.NOT_FOUND, "ARXIV_NOT_FOUND", "해당 URL의 논문을 찾을 수 없습니다.");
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
				.filename(paper.getArxivId() + ".pdf")
				.localPath(tempPdf.toString())
				.inputStreamSupplier(() -> Files.newInputStream(tempPdf))
				.build();

			// 제목은 arXiv 메타데이터를 그대로 사용
			PaperAnalysisService.Result analysis = paperAnalysisService.analyze(ref, paper.getTitle());
			return new UploadResult(paper, analysis);

		} catch (IOException e) {
			log.warn("[ARXIV] PDF download failed: {}", paper.getPdfUrl(), e);
			throw new ApiException(HttpStatus.BAD_GATEWAY, "ARXIV_DOWNLOAD_FAILED", "arXiv에서 PDF를 받을 수 없습니다.");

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

	/**
	 * 논문 상세 API 호출 (ID 기반)
	 */
	private String fetchPaperByUrl(String url) {
		String paperId = extractIdFromUrl(url);
		URI uri = UriComponentsBuilder
			.fromUriString("https://export.arxiv.org/api/query")
			.queryParam("id_list", paperId)
			.build()
			.encode()
			.toUri();

		HttpHeaders headers = new HttpHeaders();
		headers.setAccept(List.of(MediaType.APPLICATION_ATOM_XML));
		HttpEntity<Void> entity = new HttpEntity<>(headers);

		try {
			ResponseEntity<String> response = restTemplate.exchange(uri, HttpMethod.GET, entity, String.class);
			return response.getBody() != null ? response.getBody() : "";
		} catch (RestClientException e) {
			log.warn("[ARXIV] metadata request failed: {}", uri, e);
			throw new ApiException(HttpStatus.BAD_GATEWAY, "ARXIV_UNAVAILABLE", "arXiv 서버에 연결할 수 없습니다.");
		}
	}

	private String extractIdFromUrl(String url) {
		String last = url.substring(url.lastIndexOf('/') + 1);
		return last.replace(".pdf", "");
	}

	private String getText(Element parent, String tagName) {
		NodeList nodes = parent.getElementsByTagNameNS(ATOM_NS, tagName);
		if (nodes.getLength() > 0) {
			return nodes.item(0).getTextContent().trim();
		}
		return "";
	}
}