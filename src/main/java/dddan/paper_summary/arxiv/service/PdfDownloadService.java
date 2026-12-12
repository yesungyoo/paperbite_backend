package dddan.paper_summary.arxiv.service;

import org.springframework.stereotype.Service;

import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;

/**
 * arXiv 논문의 PDF를 내려받는 서비스
 * - abs 링크를 pdf 링크로 변환, .pdf 확장자·https 보정
 * - 저장 위치는 호출하는 쪽이 정한다 (임시 파일 등, 삭제도 호출하는 쪽 책임)
 */
@Service
public class PdfDownloadService {

	/**
	 * arXiv의 abs 또는 pdf 링크에서 PDF를 내려받아 target에 저장
	 * @param url    arXiv의 abs 링크 또는 pdf 링크
	 * @param target 저장할 파일 경로
	 * @throws IOException 다운로드 실패 시
	 */
	public void download(String url, Path target) throws IOException {
		String normalized = normalizeArxivPdfUrl(url);

		HttpURLConnection conn = (HttpURLConnection) URI.create(normalized).toURL().openConnection();
		conn.setInstanceFollowRedirects(true);
		conn.setRequestMethod("GET");
		conn.setConnectTimeout(15_000);
		conn.setReadTimeout(60_000);

		// arXiv는 User Agent 요구: 프로젝트 식별 가능한 User Agent로 설정 권장
		conn.setRequestProperty("User-Agent", "PaperSummaryBot/1.0 (+contact: youremail@example.com)");
		conn.setRequestProperty("Accept", "application/pdf,*/*;q=0.8");

		try {
			int code = conn.getResponseCode();
			if (code / 100 != 2) {
				throw new IOException("Failed to download PDF. HTTP " + code + " from " + normalized);
			}

			try (InputStream in = conn.getInputStream()) {
				Files.copy(in, target, StandardCopyOption.REPLACE_EXISTING);
			}
		} finally {
			conn.disconnect();
		}
	}

	/**
	 * 입력된 링크를 pdf 다운로드 가능한 링크로 정규화
	 */
	private String normalizeArxivPdfUrl(String url) {
		// abs 링크면 → pdf
		if (url.contains("arxiv.org/abs/")) {
			url = url.replace("/abs/", "/pdf/");
		}
		// pdf 링크에 .pdf가 없으면 붙여줌
		if (url.contains("arxiv.org/pdf/") && !url.endsWith(".pdf")) {
			url = url + ".pdf";
		}
		// http → https
		if (url.startsWith("http://")) {
			url = url.replace("http://", "https://");
		}
		return url;
	}
}