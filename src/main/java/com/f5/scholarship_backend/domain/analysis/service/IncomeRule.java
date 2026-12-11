package com.f5.scholarship_backend.domain.analysis.service;

import java.math.BigDecimal;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import com.f5.scholarship_backend.domain.student.dto.StudentProfileSaveRequest.IncomeScale;
import com.f5.scholarship_backend.domain.student.dto.StudentProfileSaveRequest.SpecialEligibility;
import tools.jackson.databind.JsonNode;

record IncomeRule(int year, int semester, IncomeScale scale, String operator, Set<Integer> options) {
	private static final String GROUPS = "가나다라마";
	private static final String BRACKET = "(?:10|[1-9]|[가나다라마])";
	private static final String SEPARATOR = "\\s*(?:[,，·ㆍ/]\\s*|(?:또는|혹은)\\s+)";
	private static final Pattern WHITESPACE = Pattern.compile("(?U)\\s+");
	private static final Pattern SEPARATORS = Pattern.compile("(?U)" + SEPARATOR);
	private static final String YEAR = "[1-9][0-9]{3}";
	private static final String TERM_SEPARATOR = "\\s*(?:년(?:도)?|[-–])\\s*";
	private static final String TERM = "(?<year>" + YEAR + ")" + TERM_SEPARATOR + "(?<semester>[12])\\s*학기";
	private static final String ENROLLMENT_SCOPE =
			"(?:" + YEAR + TERM_SEPARATOR + "[12]\\s*학기\\s*재학생\\s*으로서\\s*)?";
	private static final String INCOME_CRITERION =
			"(?:한국\\s*장학\\s*재단\\s*)?"
			+ "(?:(?:학자금\\s*지원\\s*(?:구간|소득\\s*구간)|소득\\s*(?:구간|분위)|지원\\s*구간)"
			+ "\\s*(?:[:：]|이)?\\s*)?"
			+ "(?<values>" + BRACKET + "(?:" + SEPARATOR + BRACKET + ")*)\\s*(?<unit>구간|분위|그룹)"
			+ "(?:\\s*(?<relation>이상|이하|이내|까지)"
			+ "\\s*(?:해당자|승인자|(?:인|의)\\s*(?:대학생|학생|자)|(?:지원|선발)\\s*가능(?:자)?)?"
			+ "|\\s*(?:해당자)?)";

	// Only accept a complete income clause. Finding a threshold inside an arbitrary sentence
	// could drop exceptions, alternatives, or a second condition.
	private static final Pattern TERM_BEFORE_CRITERION = Pattern.compile(
			"(?U)\\s*" + ENROLLMENT_SCOPE + "(?<open>\\()?\\s*" + TERM
			+ "\\s*(?:기준)?\\s*(?<close>\\))?\\s*" + INCOME_CRITERION + "\\s*[.。]?\\s*");
	private static final Pattern TERM_AFTER_CRITERION = Pattern.compile(
			"(?U)\\s*" + INCOME_CRITERION + "\\s*(?<open>\\()?\\s*" + TERM
			+ "\\s*(?:기준)?\\s*(?<close>\\))?\\s*[.。]?\\s*");
	private static final Pattern SPECIAL_TARGET = Pattern.compile(
			"(?U)\\s*(?:(?:지원\\s*)?대상\\s*[:：]\\s*)?"
			+ "(?:(?<basic>(?:국민\\s*)?기초\\s*생활(?:\\s*보장)?\\s*수급(?:자)?)"
			+ "|(?<near>차상위(?:\\s*계층)?))(?:\\s*해당자)?\\s*[.。]?\\s*");

	static Optional<IncomeRule> fromQuote(String quote, String operator, JsonNode expected) {
		if (quote == null) {
			return Optional.empty();
		}
		String normalizedQuote = WHITESPACE.matcher(quote).replaceAll(" ").strip();
		var target = TERM_BEFORE_CRITERION.matcher(normalizedQuote);
		if (!target.matches()) {
			target = TERM_AFTER_CRITERION.matcher(normalizedQuote);
			if (!target.matches()) {
				return Optional.empty();
			}
		}
		if ((target.group("open") == null) != (target.group("close") == null)) {
			return Optional.empty();
		}
		int year = Integer.parseInt(target.group("year"));
		int semester = Integer.parseInt(target.group("semester"));
		IncomeScale scale = "그룹".equals(target.group("unit")) ? IncomeScale.FIVE_GROUPS : IncomeScale.TEN_BRACKETS;
		if (scale != IncomeScale.forYear(year)) {
			return Optional.empty();
		}

		String[] values = SEPARATORS.split(target.group("values"), -1);
		String relation = target.group("relation");
		String quotedOperator = relation == null ? (values.length > 1 ? "IN" : "EQ")
				: "이상".equals(relation) ? "GTE" : "LTE";
		if (!quotedOperator.equals(operator) || (relation != null && values.length != 1)) {
			return Optional.empty();
		}
		var quoted = Arrays.stream(values).map(value -> rank(value, scale)).collect(Collectors.toSet());
		List<JsonNode> expectedValues = "IN".equals(operator)
				? expected.isArray() ? expected.valueStream().toList() : List.of()
				: List.of(expected);
		var extracted = expectedValues.stream().map(value -> rank(value, scale)).collect(Collectors.toSet());
		if (quoted.contains(null) || extracted.contains(null) || !quoted.equals(extracted)) {
			return Optional.empty();
		}
		return Optional.of(new IncomeRule(year, semester, scale, operator, quoted));
	}

	static Optional<SpecialEligibility> specialFromQuote(String quote) {
		if (quote == null) {
			return Optional.empty();
		}
		var target = SPECIAL_TARGET.matcher(quote);
		if (!target.matches()) {
			return Optional.empty();
		}
		return Optional.of(target.group("basic") != null ? SpecialEligibility.BASIC_LIVELIHOOD : SpecialEligibility.NEAR_POOR);
	}

	boolean matches(int actual) {
		return switch (operator) {
			case "GTE" -> actual >= options.iterator().next();
			case "LTE" -> actual <= options.iterator().next();
			default -> options.contains(actual);
		};
	}

	private static Integer rank(JsonNode value, IncomeScale scale) {
		if (value.isNumber() && scale == IncomeScale.TEN_BRACKETS) {
			var decimal = value.decimalValue();
			if (decimal.compareTo(BigDecimal.ONE) >= 0 && decimal.compareTo(BigDecimal.TEN) <= 0
					&& decimal.stripTrailingZeros().scale() <= 0) {
				return decimal.intValueExact();
			}
		}
		return value.isString() ? rank(value.asString(), scale) : null;
	}

	static Integer rank(String value, IncomeScale scale) {
		if (scale == IncomeScale.TEN_BRACKETS) {
			return value.matches("[1-9]|10") ? Integer.valueOf(value) : null;
		}
		int position = value.length() == 1 ? GROUPS.indexOf(value) : -1;
		return position < 0 ? null : position + 1;
	}
}
