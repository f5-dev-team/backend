package com.f5.scholarship_backend.domain.scholarship.service;

import java.time.Clock;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.function.Function;
import java.util.stream.Collectors;
import com.f5.scholarship_backend.domain.document.entity.VersionDocument;
import java.util.Set;
import com.f5.scholarship_backend.domain.document.repository.VersionDocumentRepository;
import com.f5.scholarship_backend.domain.scholarship.dto.AdminScholarshipDetailResponse;
import com.f5.scholarship_backend.domain.scholarship.dto.AdminScholarshipDetailResponse.Document;
import com.f5.scholarship_backend.domain.scholarship.dto.AdminScholarshipDetailResponse.ProcessingError;
import com.f5.scholarship_backend.domain.scholarship.dto.AdminScholarshipDetailResponse.Requirement;
import com.f5.scholarship_backend.domain.scholarship.dto.AdminScholarshipListResponse;
import com.f5.scholarship_backend.domain.scholarship.dto.AdminScholarshipListResponse.ScholarshipSummary;
import com.f5.scholarship_backend.domain.scholarship.dto.AdminScholarshipUpdateRequest;
import com.f5.scholarship_backend.domain.scholarship.entity.ScholarshipCondition;
import com.f5.scholarship_backend.domain.scholarship.repository.ScholarshipConditionRepository;
import com.f5.scholarship_backend.domain.scholarship.repository.ScholarshipRepository;
import com.f5.scholarship_backend.domain.scholarship.repository.ScholarshipVersionRepository;
import com.f5.scholarship_backend.global.exception.BusinessException;
import com.f5.scholarship_backend.global.exception.ErrorCode;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.json.JsonMapper;

import static com.f5.scholarship_backend.domain.scholarship.dto.AdminScholarshipUpdateRequest.dateOr;
import static com.f5.scholarship_backend.domain.scholarship.dto.AdminScholarshipUpdateRequest.textOr;

@Service
@Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
public class AdminScholarshipService {
	private static final Set<String> PROCESSING_STATUSES = Set.of("PENDING", "PROCESSING", "READY", "FAILED");
	private final ScholarshipRepository scholarships;
	private final ScholarshipVersionRepository versions;
	private final ScholarshipConditionRepository conditions;
	private final VersionDocumentRepository documents;
	private final JsonMapper json;
	private final Clock clock;

	public AdminScholarshipService(ScholarshipRepository scholarships, ScholarshipVersionRepository versions,
			ScholarshipConditionRepository conditions, VersionDocumentRepository documents, JsonMapper json, Clock clock) {
		this.scholarships = scholarships;
		this.versions = versions;
		this.conditions = conditions;
		this.documents = documents;
		this.json = json;
		this.clock = clock;
	}

	public AdminScholarshipListResponse findList(int page, int size, String keyword, String processingStatus) {
		if (page < 0 || size < 1 || size > 100 || keyword.length() > 255
				|| (processingStatus != null && !PROCESSING_STATUSES.contains(processingStatus))) {
			throw new BusinessException(ErrorCode.VALIDATION_ERROR);
		}
		String search = keyword.strip();
		long total = scholarships.countForAdmin(search, processingStatus);
		long totalPages = total == 0 ? 0 : (total - 1) / size + 1;
		List<ScholarshipSummary> items = page >= totalPages ? List.of()
				: scholarships.findForAdmin(search, processingStatus, PageRequest.of(page, size)).stream()
						.map(row -> new ScholarshipSummary(row.getScholarshipId().toString(), row.getTitle(), row.getSourceUrl(),
								utc(row.getCollectedAt()), row.getProcessingStatus(), utc(row.getApplicationEndAt()), row.getVersion()))
						.toList();
		return new AdminScholarshipListResponse(items, page, size, total, totalPages);
	}

	public AdminScholarshipDetailResponse findDetail(String scholarshipId) {
		long id = requireId(scholarshipId);
		var scholarship = scholarships.findById(id)
				.orElseThrow(() -> new BusinessException(ErrorCode.RESOURCE_NOT_FOUND));
		var version = versions.findFirstByScholarshipIdOrderByVersionDesc(id)
				.orElseThrow(() -> new BusinessException(ErrorCode.RESOURCE_NOT_FOUND));
		var requirements = conditions.findByScholarshipIdAndVersionOrderByConditionId(id, version.getVersion()).stream()
				.map(condition -> new Requirement(condition.getConditionId(), condition.getFieldName(), condition.getOperator(),
						condition.getExpectedValue() == null ? null : json.readTree(condition.getExpectedValue()),
						condition.getDescription(), condition.isRequired(), condition.getSourceQuote()))
				.toList();
		var originals = documents.findDocumentMetadata(id, version.getVersion()).stream()
				.map(document -> new Document(document.getDocumentId().toString(), document.getFileName(), document.getFileType()))
				.toList();
		var error = "FAILED".equals(scholarship.getProcessingStatus())
				? new ProcessingError(scholarship.getProcessingErrorCode(), scholarship.getProcessingErrorMessage()) : null;
		return new AdminScholarshipDetailResponse(scholarship.getId().toString(), version.getTitle(), version.getOrganization(),
				version.getDescription(), utc(version.getApplicationStartAt()), utc(version.getApplicationEndAt()),
				version.getApplicationPeriodText(), version.getSourceUrl(), requirements, originals, version.getVersion(),
				utc(version.getCreatedAt()), scholarship.getProcessingStatus(), utc(scholarship.getCollectedAt()), error);
	}

	@Transactional(isolation = Isolation.READ_COMMITTED)
	public AdminScholarshipDetailResponse update(String scholarshipId, AdminScholarshipUpdateRequest patch, long editor) {
		long id = requireId(scholarshipId);
		// The collector and document analysis also lock this row before inspecting the latest version.
		var scholarship = scholarships.findByIdForUpdate(id)
				.orElseThrow(() -> new BusinessException(ErrorCode.RESOURCE_NOT_FOUND));
		var current = versions.findFirstByScholarshipIdOrderByVersionDesc(id)
				.orElseThrow(() -> new BusinessException(ErrorCode.RESOURCE_NOT_FOUND));
		if (current.getVersion() != patch.version()) {
			throw new BusinessException(ErrorCode.VERSION_CONFLICT);
		}
		String title = textOr(patch.title(), current.getTitle());
		String organization = textOr(patch.organization(), current.getOrganization());
		String description = textOr(patch.description(), current.getDescription());
		Instant start = dateOr(patch.applicationStartAt(), current.getApplicationStartAt());
		Instant end = dateOr(patch.applicationEndAt(), current.getApplicationEndAt());
		String period = textOr(patch.applicationPeriodText(), current.getApplicationPeriodText());
		if (start != null && end != null && start.isAfter(end)) {
			throw new BusinessException(ErrorCode.VALIDATION_ERROR);
		}

		int nextVersion = Math.addExact(current.getVersion(), 1);
		var previous = conditions.findByScholarshipIdAndVersionOrderByConditionId(id, current.getVersion());
		var requested = patch.requirements();
		var revised = requested == null ? previous : replaceConditions(id, nextVersion, previous, requested);
		boolean sameRequirements = requested == null || sameConditions(previous, revised, requested);
		Boolean complete = current.getRequirementsComplete();
		if (requested != null && (requested.isEmpty() || !sameRequirements)) {
			// An explicit replacement supplies the full set of conditions for this revision.
			complete = !requested.isEmpty();
		}

		if (Objects.equals(title, current.getTitle()) && Objects.equals(organization, current.getOrganization())
				&& Objects.equals(description, current.getDescription()) && Objects.equals(start, current.getApplicationStartAt())
				&& Objects.equals(end, current.getApplicationEndAt()) && Objects.equals(period, current.getApplicationPeriodText())
				&& sameRequirements && Objects.equals(complete, current.getRequirementsComplete())) {
			return findDetail(scholarshipId);
		}

		Instant now = clock.instant().truncatedTo(ChronoUnit.MICROS);
		versions.saveAndFlush(current.revised(nextVersion, editor, now, title, organization, description,
				start, end, period, complete));
		conditions.saveAll(sameRequirements
				? previous.stream().map(condition -> condition.copyTo(nextVersion)).toList()
				: revised);
		documents.saveAll(documents.findDocumentMetadata(id, current.getVersion()).stream()
				.map(document -> new VersionDocument(id, nextVersion, document.getDocumentId())).toList());
		if ("PROCESSING".equals(scholarship.getProcessingStatus())) {
			// An in-flight job belongs to the previous version and cannot complete this one.
			scholarship.markPending(now);
		}
		return findDetail(scholarshipId);
	}

	private List<ScholarshipCondition> replaceConditions(long id, int nextVersion, List<ScholarshipCondition> previous,
			List<AdminScholarshipUpdateRequest.Requirement> requested) {
		var remaining = previous.stream().collect(Collectors.toMap(ScholarshipCondition::getConditionId, Function.identity()));
		var revised = new ArrayList<ScholarshipCondition>(requested.size());
		for (var input : requested) {
			var old = input.conditionId() == null ? null : remaining.remove(input.conditionId());
			if (input.conditionId() != null && old == null) {
				throw new BusinessException(ErrorCode.VALIDATION_ERROR);
			}
			var scale = old != null && input.field().equals(old.getFieldName()) && !"TEXT".equals(input.operator())
					&& Objects.equals(input.sourceQuote(), old.getSourceQuote()) ? old.getGpaScale() : null;
			if (input.description().isBlank()
					|| !ScholarshipConditionRules.isValid(input.field(), input.operator(), input.expectedValue(), scale)) {
				throw new BusinessException(ErrorCode.VALIDATION_ERROR);
			}
			String expected = input.expectedValue().isNull() ? null : json.writeValueAsString(input.expectedValue());
			revised.add(old == null
					? new ScholarshipCondition(id, nextVersion, input.field(), input.operator(), expected, input.description(),
							input.required(), input.sourceQuote(), null, null, null, null)
					: old.revise(nextVersion, input.field(), input.operator(), expected, input.description(), input.required(),
							input.sourceQuote(), scale));
		}
		return revised;
	}

	private boolean sameConditions(List<ScholarshipCondition> previous, List<ScholarshipCondition> revised,
			List<AdminScholarshipUpdateRequest.Requirement> requested) {
		if (previous.size() != revised.size()) {
			return false;
		}
		var unused = previous.stream().collect(Collectors.toMap(ScholarshipCondition::getConditionId, Function.identity()));
		var withoutIds = new ArrayList<ScholarshipCondition>();
		for (int i = 0; i < requested.size(); i++) {
			var condition = revised.get(i);
			String id = requested.get(i).conditionId();
			if (id == null) {
				withoutIds.add(condition);
			} else if (!sameCondition(unused.remove(id), condition)) {
				return false;
			}
		}
		for (var condition : withoutIds) {
			var match = unused.values().stream().filter(old -> sameCondition(old, condition)).findFirst();
			if (match.isEmpty()) {
				return false;
			}
			unused.remove(match.orElseThrow().getConditionId());
		}
		return true;
	}

	private boolean sameCondition(ScholarshipCondition old, ScholarshipCondition condition) {
		return old != null && condition.getFieldName().equals(old.getFieldName())
				&& condition.getOperator().equals(old.getOperator()) && condition.isRequired() == old.isRequired()
				&& condition.getDescription().equals(old.getDescription())
				&& Objects.equals(condition.getSourceQuote(), old.getSourceQuote())
				&& sameExpectedValue(old.getExpectedValue(), condition.getExpectedValue());
	}

	private boolean sameExpectedValue(String first, String second) {
		return Objects.equals(first, second) || (first != null && second != null
				&& json.readTree(first).equals((left, right) -> {
					if (left.isNumber() && right.isNumber()) {
						return left.decimalValue().compareTo(right.decimalValue());
					}
					return left.equals(right) ? 0 : 1;
				}, json.readTree(second)));
	}

	private static long requireId(String value) {
		try {
			long id = Long.parseLong(value);
			if (id > 0) {
				return id;
			}
		} catch (NumberFormatException invalidId) {
			throw new BusinessException(ErrorCode.RESOURCE_NOT_FOUND);
		}
		throw new BusinessException(ErrorCode.RESOURCE_NOT_FOUND);
	}

	private static OffsetDateTime utc(Instant value) {
		return value == null ? null : value.atOffset(ZoneOffset.UTC);
	}
}
