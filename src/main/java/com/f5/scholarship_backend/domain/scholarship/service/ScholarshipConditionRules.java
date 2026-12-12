package com.f5.scholarship_backend.domain.scholarship.service;

import java.math.BigDecimal;
import java.util.Arrays;
import java.util.Set;
import com.f5.scholarship_backend.domain.student.enums.NationalityType;
import tools.jackson.databind.JsonNode;

/** Shared value and operator rules for extracted and administrator-entered conditions. */
public final class ScholarshipConditionRules {
	private static final Set<String> NUMERIC_FIELDS = Set.of("grade", "cumulativeGpa", "previousSemesterGpa",
			"age", "volunteerHours");
	private static final Set<String> STRING_FIELDS = Set.of("department", "enrollmentStatus", "residenceAddress", "gender");
	private static final Set<String> OPERATORS = Set.of("GTE", "LTE", "EQ", "IN", "TEXT");

	private ScholarshipConditionRules() { }

	public static boolean isValid(String field, String operator, JsonNode expected, BigDecimal scale) {
		if (field == null || operator == null || !OPERATORS.contains(operator)) {
			return false;
		}
		if ("nationalityType".equals(field)) {
			return scale == null && "EQ".equals(operator) && expected != null && expected.isString()
					&& Arrays.stream(NationalityType.values()).anyMatch(type -> type.name().equals(expected.asString()));
		}
		boolean numeric = NUMERIC_FIELDS.contains(field);
		boolean text = STRING_FIELDS.contains(field);
		boolean income = "incomeBracket".equals(field);
		if (!numeric && !text && !income && !"other".equals(field)) {
			return false;
		}
		boolean valid = switch (operator) {
			case "TEXT" -> expected == null || expected.isNull();
			case "GTE", "LTE" -> (numeric || income) && expected != null && expected.isNumber();
			case "EQ" -> validScalar(expected, numeric || income, text || income);
			case "IN" -> validList(expected, numeric || income, text || income);
			default -> false;
		};
		boolean gpa = "cumulativeGpa".equals(field) || "previousSemesterGpa".equals(field);
		return valid && (scale == null || (gpa && !"TEXT".equals(operator) && scale.signum() > 0
				&& scale.compareTo(new BigDecimal("99.99")) <= 0 && scale.stripTrailingZeros().scale() <= 2
				&& !exceedsScale(expected, scale)));
	}

	private static boolean exceedsScale(JsonNode value, BigDecimal scale) {
		if (value.isArray()) {
			return value.valueStream().anyMatch(element -> element.isNumber() && element.decimalValue().compareTo(scale) > 0);
		}
		return value.isNumber() && value.decimalValue().compareTo(scale) > 0;
	}

	private static boolean validScalar(JsonNode value, boolean canBeNumber, boolean canBeText) {
		return value != null && ((canBeNumber && value.isNumber())
				|| (canBeText && value.isString() && !value.asString().isBlank()));
	}

	private static boolean validList(JsonNode value, boolean canBeNumber, boolean canBeText) {
		if (value == null || !value.isArray() || value.isEmpty()) {
			return false;
		}
		boolean numeric = value.get(0).isNumber();
		for (JsonNode element : value) {
			if (element.isNumber() != numeric || !validScalar(element, canBeNumber, canBeText)) {
				return false;
			}
		}
		return true;
	}
}
