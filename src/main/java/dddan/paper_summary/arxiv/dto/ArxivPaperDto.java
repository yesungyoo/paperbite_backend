package dddan.paper_summary.arxiv.dto;

import com.fasterxml.jackson.annotation.JsonIgnore;
import lombok.Getter;
import lombok.Setter;

import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.format.DateTimeParseException;
import java.util.List;

@Getter
@Setter
public class ArxivPaperDto {
	private String arxivId;
	private String title;
	private String summary;

	@JsonIgnore
	private String published;

	@JsonIgnore
	private String updated;

	private List<String> authors;
	private String idUrl;
	private String pdfUrl;

	// 날짜만 담는 필드 (원본이 비었거나 형식이 틀리면 null)
	private LocalDate publishedDate;
	private LocalDate updatedDate;

	public ArxivPaperDto(String arxivId, String title, String summary, String published, String updated,
		List<String> authors, String idUrl, String pdfUrl) {
		this.arxivId = arxivId;
		this.title = title;
		this.summary = summary;
		this.published = published;
		this.updated = updated;
		this.authors = authors;
		this.idUrl = idUrl;
		this.pdfUrl = pdfUrl;

		this.publishedDate = parseDate(published);
		this.updatedDate = parseDate(updated);
	}

	private static LocalDate parseDate(String value) {
		if (value == null || value.isBlank()) return null;
		try {
			return OffsetDateTime.parse(value).toLocalDate();
		} catch (DateTimeParseException e) {
			return null;
		}
	}
}