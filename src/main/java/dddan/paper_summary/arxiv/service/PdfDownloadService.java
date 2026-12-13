package dddan.paper_summary.arxiv.service;

import dddan.paper_summary.arxiv.config.ArxivProperties;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.Locale;

/**
 * arXiv 논문의 PDF를 내려받는 서비스
 * - abs 링크를 pdf 링크로 변환, .pdf 확장자·https 보정
 * - https + arxiv.org 호스트만 허용 (리다이렉트 포함)
 * - 형식이 잘못된 주소는 IOException으로 감싸 다운로드 실패로 처리
 * - 설정된 최대 크기를 넘으면 중단하고, 내용이 PDF(%PDF-)가 아니면 실패로 처리
 * - 저장 위치는 호출하는 쪽이 정한다 (임시 파일 등, 삭제도 호출하는 쪽 책임)
 */
@Service
@RequiredArgsConstructor
public class PdfDownloadService {

	private static final int MAX_REDIRECTS = 3;
	private static final byte[] PDF_MAGIC = "%PDF-".getBytes(StandardCharsets.US_ASCII);

	private final ArxivProperties properties;

	/** 최대 크기 초과 */
	public static class PdfTooLargeException extends IOException {
		public PdfTooLargeException(String message) { super(message); }
	}

	/**
	 * arXiv의 abs 또는 pdf 링크에서 PDF를 내려받아 target에 저장
	 * @throws PdfTooLargeException 최대 크기 초과
	 * @throws IOException 그 외 다운로드 실패 (HTTP 오류, PDF 아님, 허용되지 않은 주소, 잘못된 URL 등)
	 */
	public void download(String url, Path target) throws IOException {
		String current = normalizeArxivPdfUrl(url);

		for (int i = 0; i <= MAX_REDIRECTS; i++) {
			URI uri = toAllowedUri(current);

			HttpURLConnection conn = (HttpURLConnection) uri.toURL().openConnection();
			conn.setInstanceFollowRedirects(false);   // 리다이렉트는 호스트를 확인하며 직접 따라감
			conn.setRequestMethod("GET");
			conn.setConnectTimeout((int) properties.connectTimeout().toMillis());
			conn.setReadTimeout((int) properties.downloadReadTimeout().toMillis());
			conn.setRequestProperty("User-Agent", properties.userAgent());
			conn.setRequestProperty("Accept", "application/pdf,*/*;q=0.8");

			try {
				int code = conn.getResponseCode();

				if (code >= 300 && code < 400) {
					String location = conn.getHeaderField("Location");
					if (location == null) throw new IOException("Redirect without Location from " + current);
					current = resolveLocation(uri, location);
					continue;
				}
				if (code / 100 != 2) {
					throw new IOException("Failed to download PDF. HTTP " + code + " from " + current);
				}

				long maxBytes = properties.maxPdfSize().toBytes();
				if (conn.getContentLengthLong() > maxBytes) {
					throw new PdfTooLargeException("PDF size " + conn.getContentLengthLong() + " exceeds " + maxBytes);
				}

				try (InputStream in = conn.getInputStream()) {
					copyPdf(in, target, maxBytes);
				}
				return;

			} finally {
				conn.disconnect();
			}
		}
		throw new IOException("Too many redirects: " + url);
	}

	/** 첫 바이트로 PDF인지 확인하고, 최대 크기를 넘으면 중단하며 복사 */
	static void copyPdf(InputStream in, Path target, long maxBytes) throws IOException {
		byte[] head = in.readNBytes(PDF_MAGIC.length);
		if (!Arrays.equals(head, PDF_MAGIC)) {
			throw new IOException("Downloaded content is not a PDF");
		}

		try (OutputStream out = Files.newOutputStream(target)) {
			out.write(head);
			long total = head.length;
			byte[] buf = new byte[8192];
			int n;
			while ((n = in.read(buf)) != -1) {
				total += n;
				if (total > maxBytes) {
					throw new PdfTooLargeException("PDF exceeds " + maxBytes + " bytes");
				}
				out.write(buf, 0, n);
			}
		}
	}

	/**
	 * 문자열 주소를 URI로 바꾸고 https + arxiv.org 호스트인지 확인
	 * - 형식 오류(IllegalArgumentException)도 IOException으로 감싼다
	 */
	static URI toAllowedUri(String url) throws IOException {
		URI uri;
		try {
			uri = URI.create(url);
		} catch (IllegalArgumentException e) {
			throw new IOException("Invalid URL: " + url, e);
		}

		if (!"https".equalsIgnoreCase(uri.getScheme())) {
			throw new IOException("Only https is allowed: " + url);
		}
		String host = uri.getHost();
		if (host == null) {
			throw new IOException("Host not allowed: null");
		}
		String lower = host.toLowerCase(Locale.ROOT);
		if (!(lower.equals("arxiv.org") || lower.endsWith(".arxiv.org"))) {
			throw new IOException("Host not allowed: " + host);
		}
		return uri;
	}

	/** 리다이렉트 Location을 현재 주소 기준으로 해석 (형식 오류는 IOException) */
	private static String resolveLocation(URI base, String location) throws IOException {
		try {
			return base.resolve(location).toString();
		} catch (IllegalArgumentException e) {
			throw new IOException("Invalid redirect location: " + location, e);
		}
	}

	/**
	 * 입력된 링크를 pdf 다운로드 가능한 링크로 정규화
	 */
	private String normalizeArxivPdfUrl(String url) {
		if (url.contains("arxiv.org/abs/")) {
			url = url.replace("/abs/", "/pdf/");
		}
		if (url.contains("arxiv.org/pdf/") && !url.endsWith(".pdf")) {
			url = url + ".pdf";
		}
		if (url.startsWith("http://")) {
			url = url.replace("http://", "https://");
		}
		return url;
	}
}