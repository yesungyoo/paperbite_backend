package dddan.paper_summary.arxiv.service;

import dddan.paper_summary.arxiv.dto.ArxivPaperDto;
import lombok.extern.slf4j.Slf4j;
import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.NodeList;

import javax.xml.parsers.DocumentBuilderFactory;
import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

/**
 * arXiv API(Atom XML) 응답을 ArxivPaperDto 목록으로 변환한다.
 * - 항목 하나가 깨져도 나머지 항목은 그대로 반환한다. (항목 단위로 건너뜀)
 * - 존재하지 않는 ID 등은 arXiv가 오류 항목(id: .../api/errors#...)으로 응답하므로 명시적으로 제외한다.
 * - XML 자체를 읽을 수 없으면 IllegalArgumentException을 던진다.
 */
@Slf4j
public final class ArxivResponseParser {

	private static final String ATOM_NS = "http://www.w3.org/2005/Atom";

	private ArxivResponseParser() {}

	public static List<ArxivPaperDto> parse(String xml) {
		if (xml == null || xml.isBlank()) return List.of();

		Document doc;
		try {
			DocumentBuilderFactory factory = DocumentBuilderFactory.newInstance();
			factory.setNamespaceAware(true);
			// XXE 방지: DOCTYPE 선언 자체를 허용하지 않음
			factory.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);
			doc = factory.newDocumentBuilder()
				.parse(new ByteArrayInputStream(xml.getBytes(StandardCharsets.UTF_8)));
		} catch (Exception e) {
			throw new IllegalArgumentException("arXiv 응답 XML을 읽을 수 없음: " + e.getMessage(), e);
		}

		NodeList entries = doc.getElementsByTagNameNS(ATOM_NS, "entry");
		List<ArxivPaperDto> papers = new ArrayList<>();

		for (int i = 0; i < entries.getLength(); i++) {
			Element entry = (Element) entries.item(i);
			try {
				ArxivPaperDto dto = toDto(entry);
				if (dto != null) papers.add(dto);
			} catch (RuntimeException e) {
				log.warn("[ARXIV] entry skipped: {}", e.getMessage());
			}
		}
		return papers;
	}

	private static ArxivPaperDto toDto(Element entry) {
		String idUrl = text(entry, "id").replace("http://", "https://");

		// 오류 항목 제외 (존재하지 않는 ID, 잘못된 형식 등)
		if (idUrl.isBlank() || idUrl.contains("/api/errors")) return null;

		String arxivId = ArxivIdExtractor.extract(idUrl).orElse(null);
		if (arxivId == null) return null;

		List<String> authors = new ArrayList<>();
		NodeList authorNodes = entry.getElementsByTagNameNS(ATOM_NS, "author");
		for (int j = 0; j < authorNodes.getLength(); j++) {
			authors.add(text((Element) authorNodes.item(j), "name"));
		}

		return new ArxivPaperDto(
			arxivId,
			text(entry, "title"),
			text(entry, "summary"),
			text(entry, "published"),
			text(entry, "updated"),
			authors,
			idUrl,
			pdfUrl(entry, arxivId)
		);
	}

	private static String pdfUrl(Element entry, String arxivId) {
		NodeList links = entry.getElementsByTagNameNS(ATOM_NS, "link");
		for (int j = 0; j < links.getLength(); j++) {
			Element link = (Element) links.item(j);
			if ("application/pdf".equals(link.getAttribute("type"))) {
				String href = link.getAttribute("href").replace("http://", "https://");
				if (!href.isBlank()) return href.endsWith(".pdf") ? href : href + ".pdf";
			}
		}
		return "https://arxiv.org/pdf/" + arxivId + ".pdf";
	}

	private static String text(Element parent, String tagName) {
		NodeList nodes = parent.getElementsByTagNameNS(ATOM_NS, tagName);
		return nodes.getLength() > 0 ? nodes.item(0).getTextContent().trim() : "";
	}
}