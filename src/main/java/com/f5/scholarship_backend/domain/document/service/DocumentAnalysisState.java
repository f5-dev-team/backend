package com.f5.scholarship_backend.domain.document.service;

import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.DateTimeException;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.stream.Collectors;
import com.f5.scholarship_backend.domain.crawl.repository.CrawlStateRepository;
import com.f5.scholarship_backend.domain.document.client.DocumentException;
import com.f5.scholarship_backend.domain.document.config.DocumentAnalysisProperties;
import com.f5.scholarship_backend.domain.document.dto.DocumentAnalysisRequest;
import com.f5.scholarship_backend.domain.document.dto.DocumentAnalysisResult;
import com.f5.scholarship_backend.domain.document.enums.OriginalFileType;
import com.f5.scholarship_backend.domain.document.repository.VersionDocumentRepository;
import com.f5.scholarship_backend.domain.document.repository.VersionDocumentRepository.DocumentAnalysisSource;
import com.f5.scholarship_backend.domain.scholarship.entity.Scholarship;
import com.f5.scholarship_backend.domain.scholarship.entity.ScholarshipVersion;
import com.f5.scholarship_backend.domain.scholarship.repository.ScholarshipConditionRepository;
import com.f5.scholarship_backend.domain.scholarship.repository.ScholarshipRepository;
import com.f5.scholarship_backend.domain.scholarship.repository.ScholarshipVersionRepository;
import org.jsoup.Jsoup;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import static com.f5.scholarship_backend.domain.document.client.DocumentAnalysisClient.EXTERNAL_FAILURE;
import static com.f5.scholarship_backend.domain.document.client.DocumentAnalysisClient.INVALID_RESPONSE;
import static com.f5.scholarship_backend.domain.document.client.DocumentAnalysisClient.REQUEST_REJECTED;
import static com.f5.scholarship_backend.domain.document.client.DocumentAnalysisClient.TIMEOUT;

@Service
class DocumentAnalysisState {
	private static final Duration JOB_TIMEOUT = Duration.ofMinutes(2);
	private static final Duration CLAIM_DURATION = Duration.ofSeconds(15);
	private static final Duration RETRY_POLL_AFTER = Duration.ofSeconds(2);
	private final ScholarshipRepository scholarships;
	private final ScholarshipVersionRepository versions;
	private final ScholarshipConditionRepository conditions;
	private final CrawlStateRepository crawlStates;
	private final VersionDocumentRepository documents;
	private final DocumentAnalysisRequirements requirements;
	private final DocumentAnalysisProperties properties;
	private final JsonMapper json;
	private final Clock clock;

	DocumentAnalysisState(ScholarshipRepository scholarships, ScholarshipVersionRepository versions,
			ScholarshipConditionRepository conditions, CrawlStateRepository crawlStates, VersionDocumentRepository documents,
			DocumentAnalysisRequirements requirements, DocumentAnalysisProperties properties, JsonMapper json, Clock clock) {
		this.scholarships = scholarships;
		this.versions = versions;
		this.conditions = conditions;
		this.crawlStates = crawlStates;
		this.documents = documents;
		this.requirements = requirements;
		this.properties = properties;
		this.json = json;
		this.clock = clock;
	}

	/** Reserve one HTTP exchange, then commit before touching FastAPI. */
	@Transactional(isolation = Isolation.READ_COMMITTED)
	public Optional<Claim> takeNext() {
		Instant now = now();
		var candidates = scholarships.findDocumentAnalysisCandidates(now, now.minus(JOB_TIMEOUT), PageRequest.of(0, 1));
		if (candidates.isEmpty()) {
			return Optional.empty();
		}
		var scholarship = scholarships.findByIdForUpdate(candidates.get(0)).orElseThrow();
		var current = latestCrawlerVersion(scholarship.getId());
		if (current.isEmpty()) {
			return Optional.empty();
		}
		int version = current.orElseThrow();
		Instant reserveUntil = now.plus(CLAIM_DURATION);
		if ("PENDING".equals(scholarship.getProcessingStatus())) {
			var source = versions.findById(new ScholarshipVersion.Key(scholarship.getId(), version)).orElseThrow();
			if (source.getRequirementsComplete() != null || conditions.existsByScholarshipIdAndVersion(scholarship.getId(), version)) {
				fail(scholarship, "CONDITION_EXTRACTION_FAILED", now);
				return Optional.empty();
			}
			try {
				var request = buildRequest(source);
				scholarship.startDocumentAnalysis(version, now, reserveUntil);
				return Optional.of(new Claim(scholarship.getId(), version, reserveUntil, null, request));
			} catch (DocumentException incompleteSource) {
				fail(scholarship, incompleteSource.code(), now);
				return Optional.empty();
			}
		}
		if (!"PROCESSING".equals(scholarship.getProcessingStatus()) || scholarship.getDocumentAnalysisNextAt() == null
				|| scholarship.getDocumentAnalysisNextAt().isAfter(now)) {
			return Optional.empty();
		}
		if (!Objects.equals(scholarship.getDocumentAnalysisVersion(), version)) {
			scholarship.markPending(now);
			return Optional.empty();
		}
		if (!scholarship.getStatusUpdatedAt().plus(JOB_TIMEOUT).isAfter(now)) {
			fail(scholarship, TIMEOUT, now);
			return Optional.empty();
		}
		String remoteId = scholarship.getDocumentAnalysisId();
		if (remoteId == null) {
			return Optional.empty();
		}
		scholarship.scheduleDocumentAnalysis(remoteId, reserveUntil);
		return Optional.of(new Claim(scholarship.getId(), version, reserveUntil, remoteId, null));
	}

	@Transactional
	public void scheduleNext(Claim claim, String remoteId) {
		currentClaim(claim).ifPresent(scholarship -> scholarship.scheduleDocumentAnalysis(remoteId, now().plus(RETRY_POLL_AFTER)));
	}

	@Transactional
	public void complete(Claim claim, DocumentAnalysisResult result) {
		var current = currentClaim(claim);
		if (current.isEmpty()) {
			return;
		}
		var scholarship = current.orElseThrow();
		var version = versions.findById(new ScholarshipVersion.Key(claim.scholarshipId(), claim.version())).orElseThrow();
		if (version.getRequirementsComplete() != null || conditions.existsByScholarshipIdAndVersion(claim.scholarshipId(), claim.version())) {
			fail(scholarship, "CONDITION_EXTRACTION_FAILED", now());
			return;
		}
		var attachments = analysisAttachments(version);
		var ids = attachments.files().stream().map(document -> document.getDocumentId().toString())
				.collect(Collectors.toSet());
		var validated = requirements.validate(result, claim.scholarshipId(), claim.version(), ids);
		conditions.saveAll(validated);
		version.recordConditionExtraction(result.requirementsComplete() && attachments.complete());
		recordApplicationPeriod(version, result);
		scholarship.finishDocumentAnalysis(now());
	}

	private static void recordApplicationPeriod(ScholarshipVersion version, DocumentAnalysisResult result) {
		Instant start = parseApplicationDate(result.applicationStartAt(), LocalTime.MIDNIGHT);
		Instant end = parseApplicationDate(result.applicationEndAt(), LocalTime.of(23, 59, 59));
		if (start != null && end != null && start.isAfter(end)) {
			start = null;
			end = null;
		}
		String text = result.applicationPeriodText();
		if (text != null && (text.isBlank() || text.getBytes(StandardCharsets.UTF_8).length > 65_535)) {
			text = null;
		}
		if (start != null || end != null || text != null) {
			version.recordApplicationPeriod(start, end, text);
		}
	}

	private static Instant parseApplicationDate(String value, LocalTime dateOnlyTime) {
		if (value == null || value.isBlank()) {
			return null;
		}
		try {
			String date = value.strip();
			Instant instant = date.length() == 10
					? LocalDate.parse(date).atTime(dateOnlyTime).atZone(ZoneId.of("Asia/Seoul")).toInstant()
					: OffsetDateTime.parse(date).toInstant();
			int utcYear = instant.atOffset(ZoneOffset.UTC).getYear();
			return utcYear >= 1000 && utcYear <= 9999 ? instant.truncatedTo(ChronoUnit.MICROS) : null;
		} catch (DateTimeException invalidDate) {
			return null;
		}
	}

	@Transactional
	public void reject(Claim claim, String code) {
		currentClaim(claim).ifPresent(scholarship -> fail(scholarship, code, now()));
	}

	private Optional<Integer> latestCrawlerVersion(long id) {
		if (crawlStates.existsByScholarshipIdAndRequiresReviewTrue(id)) {
			return Optional.empty();
		}
		return versions.findTopByScholarshipIdOrderByVersionDesc(id)
				.filter(version -> "CRAWLER".equals(version.getOrigin()) && version.getChangedByUserId() == null)
				.map(ScholarshipVersionRepository.DocumentVersion::getVersion);
	}

	private Optional<Scholarship> currentClaim(Claim claim) {
		return scholarships.findByIdForUpdate(claim.scholarshipId()).filter(scholarship ->
				"PROCESSING".equals(scholarship.getProcessingStatus())
				&& Objects.equals(scholarship.getDocumentAnalysisVersion(), claim.version())
				&& claim.reservedUntil().equals(scholarship.getDocumentAnalysisNextAt())
				&& latestCrawlerVersion(claim.scholarshipId()).filter(version -> version == claim.version()).isPresent());
	}

	private DocumentAnalysisRequest buildRequest(ScholarshipVersion version) {
		long id = version.getScholarshipId();
		var files = analysisAttachments(version).files();
		if (files.stream().anyMatch(file -> !Objects.equals(properties.sourceBucket(), file.getBucket()))) {
			throw DocumentException.storage();
		}
		String text = version.getSourceText() == null ? "" : Jsoup.parse(version.getSourceText()).text();
		if (text.isBlank() && files.isEmpty()) {
			throw DocumentException.download();
		}
		List<DocumentAnalysisRequest.Document> inputs = files.stream()
				.map(file -> new DocumentAnalysisRequest.Document(file.getDocumentId().toString(), file.getObjectKey()))
				.toList();
		var publishedDate = version.getPublishedDate();
		return new DocumentAnalysisRequest(Long.toString(id), version.getVersion(), text.isBlank() ? null : text, inputs,
				publishedDate == null ? null : publishedDate.toString(), version.getTitle());
	}

	private AnalysisAttachments analysisAttachments(ScholarshipVersion version) {
		var stored = documents.findDocumentAnalysisSources(version.getScholarshipId(), version.getVersion());
		var analyzable = stored.stream()
				.filter(file -> OriginalFileType.valueOf(file.getFileType()).supportsDocumentAnalysis()).toList();
		boolean complete = stored.size() == analyzable.size();
		String metadata = version.getSourceAttachments();
		if (metadata == null) {
			return new AnalysisAttachments(analyzable, complete);
		}
		try {
			var attachments = json.readTree(metadata);
			if (!attachments.isArray()) {
				throw DocumentException.download();
			}
			var unmatched = attachments.valueStream().filter(attachment -> !hasLinkedDocument(attachment, stored)).toList();
			var required = unmatched.stream().filter(attachment -> !canSkipUnlinkedAttachment(attachment)).toList();
			if (!required.isEmpty() && !matchesImportedAttachments(version, required, stored)) {
				throw DocumentException.download();
			}
			return new AnalysisAttachments(analyzable, complete && unmatched.size() == required.size());
		} catch (JacksonException invalidLinks) {
			throw DocumentException.download();
		}
	}

	private static boolean canSkipUnlinkedAttachment(JsonNode attachment) {
		var name = attachment.path("name");
		var url = attachment.path("url");
		var documentId = attachment.get("documentId");
		if ((documentId != null && !documentId.isNull()) || !name.isString() || name.asString().isBlank()
				|| !url.isString() || url.asString().isBlank()) {
			return false;
		}
		var type = OriginalFileType.fromName(name.asString()).orElse(null);
		// Older snapshots can have an unlinked HWPX from before the crawler could store that format.
		return type != OriginalFileType.PDF && type != OriginalFileType.HWP;
	}

	private record AnalysisAttachments(List<DocumentAnalysisSource> files, boolean complete) { }

	private static boolean hasLinkedDocument(JsonNode attachment, List<DocumentAnalysisSource> files) {
		var url = attachment.path("url");
		if (!url.isString() || url.asString().isBlank()) {
			return false;
		}
		var documentId = attachment.get("documentId");
		if (documentId == null) {
			// Older versions kept the URL only. Match against a document linked to this version.
			return files.stream().filter(file -> url.asString().equals(file.getSourceUrl())).limit(2).count() == 1;
		}
		return documentId.isIntegralNumber() && documentId.canConvertToLong()
				&& files.stream().anyMatch(file -> file.getDocumentId().equals(documentId.asLong()));
	}

	private boolean matchesImportedAttachments(ScholarshipVersion version, List<JsonNode> unmatched,
			List<DocumentAnalysisSource> files) {
		if (unmatched.stream().anyMatch(attachment -> attachment.has("documentId")
				|| !attachment.path("url").isString() || attachment.path("url").asString().isBlank()
				|| !attachment.path("name").isString())) {
			return false;
		}
		// A legacy alias can be resolved only from the payload of this exact imported version.
		var imported = crawlStates.findById(version.getScholarshipId()).filter(crawl ->
				crawl.getLastImportedVersion() == version.getVersion() && crawl.getLastSourceFingerprint() != null
						&& crawl.getLastSourceFingerprint().equals(crawl.getCandidateFingerprint())
						&& crawl.getCandidatePayload() != null);
		if (imported.isEmpty()) {
			return false;
		}
		var stored = json.readTree(imported.orElseThrow().getCandidatePayload()).path("files");
		var linkedHashes = files.stream().map(DocumentAnalysisSource::getSha256).collect(Collectors.toSet());
		return stored.isArray() && unmatched.stream().allMatch(attachment -> stored.valueStream().anyMatch(file ->
				attachment.path("url").equals(file.path("sourceUrl")) && attachment.path("name").equals(file.path("name"))
						&& file.path("sha256").isString() && linkedHashes.contains(file.path("sha256").asString())));
	}

	private void fail(Scholarship scholarship, String code, Instant now) {
		String message = switch (code) {
			case TIMEOUT -> "문서 분석 응답 시간을 초과했습니다.";
			case EXTERNAL_FAILURE -> "문서 분석 서버를 사용할 수 없습니다.";
			case REQUEST_REJECTED -> "문서 분석 서버가 요청을 거절했습니다.";
			case INVALID_RESPONSE -> "문서 분석 서버의 응답을 확인할 수 없습니다.";
			case "DOCUMENT_FETCH_FAILED", "STORAGE_FAILED" -> "문서 분석에 필요한 공고 원본을 확인해 주세요.";
			default -> "공고 자격조건을 확인할 수 없습니다.";
		};
		scholarship.failDocumentAnalysis(code, message, now);
	}

	private Instant now() {
		return clock.instant().truncatedTo(ChronoUnit.MICROS);
	}

	record Claim(long scholarshipId, int version, Instant reservedUntil, String remoteId, DocumentAnalysisRequest request) { }
}
