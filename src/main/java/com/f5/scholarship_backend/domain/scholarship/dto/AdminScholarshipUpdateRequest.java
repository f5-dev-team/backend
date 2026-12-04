package com.f5.scholarship_backend.domain.scholarship.dto;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.format.DateTimeParseException;
import java.util.List;
import java.util.Set;
import com.fasterxml.jackson.annotation.JsonCreator;
import com.f5.scholarship_backend.global.exception.BusinessException;
import com.f5.scholarship_backend.global.exception.ErrorCode;
import io.swagger.v3.oas.annotations.media.Schema;
import tools.jackson.databind.JsonNode;

public record AdminScholarshipUpdateRequest(
		@Schema(requiredMode = Schema.RequiredMode.REQUIRED, minimum = "1") int version,
		@Schema(type = "string", maxLength = 255) JsonNode title,
		@Schema(type = "string", maxLength = 255, nullable = true) JsonNode organization,
		@Schema(type = "string", nullable = true) JsonNode description,
		@Schema(type = "string", format = "date-time", nullable = true) JsonNode applicationStartAt,
		@Schema(type = "string", format = "date-time", nullable = true) JsonNode applicationEndAt,
		@Schema(type = "string", nullable = true) JsonNode applicationPeriodText,
		List<Requirement> requirements) {
	private static final Instant MIN_DATE = Instant.parse("1000-01-01T00:00:00Z");
	private static final Instant MAX_DATE_EXCLUSIVE = Instant.parse("+10000-01-01T00:00:00Z");
	private static final Set<String> FIELDS = Set.of("version", "title", "organization", "description",
			"applicationStartAt", "applicationEndAt", "applicationPeriodText", "requirements");

	@JsonCreator(mode = JsonCreator.Mode.DELEGATING)
	public static AdminScholarshipUpdateRequest parse(JsonNode body) {
		if (body == null || !body.isObject() || body.size() < 2
				|| !FIELDS.containsAll(body.propertyNames())) {
			throw invalid();
		}
		var version = body.path("version");
		if (!version.isIntegralNumber() || !version.canConvertToInt() || version.asInt() < 1) {
			throw invalid();
		}
		var title = body.path("title");
		validateShortText(title, false);
		var organization = body.path("organization");
		validateShortText(organization, true);
		var description = body.path("description");
		var periodText = body.path("applicationPeriodText");
		validateText(description);
		validateText(periodText);
		var requirements = body.get("requirements");
		if (requirements != null && !requirements.isArray()) {
			throw invalid();
		}
		return new AdminScholarshipUpdateRequest(version.asInt(), title, organization, description,
				body.path("applicationStartAt"), body.path("applicationEndAt"), periodText,
				requirements == null ? null : requirements.valueStream().map(Requirement::parse).toList());
	}

	public static String textOr(JsonNode field, String current) {
		return field.isMissingNode() ? current : field.isNull() ? null : field.asString();
	}

	public static Instant dateOr(JsonNode field, Instant current) {
		if (field.isMissingNode()) {
			return current;
		}
		if (field.isNull()) {
			return null;
		}
		if (!field.isString()) {
			throw invalid();
		}
		try {
			var date = OffsetDateTime.parse(field.asString()).toInstant();
			if (date.isBefore(MIN_DATE) || !date.isBefore(MAX_DATE_EXCLUSIVE) || date.getNano() % 1000 != 0) {
				throw invalid();
			}
			return date;
		} catch (DateTimeParseException invalidDate) {
			throw invalid();
		}
	}

	public record Requirement(String conditionId, String field, String operator, JsonNode expectedValue,
			String description, boolean required, String sourceQuote) {
		private static final Set<String> REQUIRED_FIELDS = Set.of("field", "operator", "expectedValue",
				"description", "required", "sourceQuote");

		private static Requirement parse(JsonNode row) {
			if (!row.isObject() || !row.propertyNames().containsAll(REQUIRED_FIELDS)
					|| row.size() != REQUIRED_FIELDS.size() + (row.has("conditionId") ? 1 : 0)
					|| !row.path("field").isString() || !row.path("operator").isString()
					|| !row.path("description").isString() || !row.path("required").isBoolean()) {
				throw invalid();
			}
			var id = row.path("conditionId");
			if (!id.isMissingNode() && (!id.isString() || id.asString().isBlank())) {
				throw invalid();
			}
			validateText(row.get("description"));
			validateText(row.get("sourceQuote"));
			return new Requirement(textOr(id, null), row.get("field").asString(), row.get("operator").asString(),
					row.get("expectedValue"), row.get("description").asString(), row.get("required").asBoolean(),
					textOr(row.get("sourceQuote"), null));
		}
	}

	private static void validateShortText(JsonNode node, boolean nullable) {
		if (node.isMissingNode() || (nullable && node.isNull())) {
			return;
		}
		if (!node.isString()) {
			throw invalid();
		}
		String value = node.asString();
		if ((!nullable && value.isBlank()) || value.codePointCount(0, value.length()) > 255) {
			throw invalid();
		}
	}

	private static void validateText(JsonNode node) {
		if (!node.isMissingNode() && !node.isNull()
				&& (!node.isString() || node.asString().getBytes(StandardCharsets.UTF_8).length > 65535)) {
			throw invalid();
		}
	}

	private static BusinessException invalid() {
		return new BusinessException(ErrorCode.VALIDATION_ERROR);
	}
}
