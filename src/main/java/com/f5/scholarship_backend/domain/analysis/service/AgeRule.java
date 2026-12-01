package com.f5.scholarship_backend.domain.analysis.service;

import java.math.BigDecimal;
import java.time.DateTimeException;
import java.time.LocalDate;
import java.time.Period;
import java.util.Optional;
import java.util.regex.Pattern;
import com.f5.scholarship_backend.domain.matching.enums.NumericOperator;

/** A single age bound with an explicit calculation method and reference date or year. */
record AgeRule(NumericOperator operator, BigDecimal threshold, boolean calendarYearAge, int referenceYear,
		LocalDate referenceDate) {
	private static final String REFERENCE = "(?<reference>[0-9]{4}(?:"
			+ "\\s*년(?:\\s*[0-9]{1,2}\\s*월\\s*[0-9]{1,2}\\s*일)?"
			+ "|-[0-9]{1,2}-[0-9]{1,2}|\\.\\s*[0-9]{1,2}\\.\\s*[0-9]{1,2}\\.?))\\s*기준";
	private static final String BOUND = "(?<method>만(?:\\s*나이)?|연\\s*나이)\\s*"
			+ "(?:기준\\s*)?(?<threshold>[0-9]{1,3})\\s*세\\s*(?<relation>이상|이하)";
	private static final Pattern DATE_FIRST = Pattern.compile(REFERENCE + "\\s*[:：,]?\\s*" + BOUND + "\\s*[.。]?");
	private static final Pattern BOUND_FIRST = Pattern.compile(BOUND + "\\s*\\(\\s*" + REFERENCE + "\\s*\\)\\s*[.。]?");

	static Optional<AgeRule> fromQuote(String quote, String operator, BigDecimal expected) {
		if (quote == null) {
			return Optional.empty();
		}
		String source = quote.strip();
		var bound = DATE_FIRST.matcher(source);
		if (!bound.matches()) {
			bound = BOUND_FIRST.matcher(source);
			if (!bound.matches()) {
				return Optional.empty();
			}
		}
		var limit = new BigDecimal(bound.group("threshold"));
		var relation = "이상".equals(bound.group("relation")) ? NumericOperator.GTE : NumericOperator.LTE;
		if (!relation.name().equals(operator) || expected.compareTo(limit) != 0) {
			return Optional.empty();
		}

		boolean calendarYearAge = bound.group("method").startsWith("연");
		String reference = bound.group("reference").replaceAll("\\s+", "");
		int year = Integer.parseInt(reference.substring(0, 4));
		if (year == 0) {
			return Optional.empty();
		}
		if (reference.length() == 5 && reference.endsWith("년")) {
			return calendarYearAge ? Optional.of(new AgeRule(relation, limit, true, year, null)) : Optional.empty();
		}

		var dateParts = reference.replace('년', '-').replace('월', '-').replace('일', '-').replace('.', '-').split("-");
		try {
			LocalDate date = LocalDate.of(year, Integer.parseInt(dateParts[1]), Integer.parseInt(dateParts[2]));
			return Optional.of(new AgeRule(relation, limit, calendarYearAge, year, date));
		} catch (DateTimeException invalidDate) {
			return Optional.empty();
		}
	}

	AgeCalculation ageAt(String birthDate) {
		if (birthDate == null) {
			return new AgeCalculation(null, false);
		}
		try {
			LocalDate birth = LocalDate.parse(birthDate);
			if (birth.getYear() < 1) {
				return new AgeCalculation(null, false);
			}
			if (birth.getYear() > referenceYear || (referenceDate != null && birth.isAfter(referenceDate))) {
				return new AgeCalculation(null, true);
			}
			int age = calendarYearAge ? referenceYear - birth.getYear() : Period.between(birth, referenceDate).getYears();
			return new AgeCalculation(age, false);
		} catch (DateTimeException invalidBirthDate) {
			return new AgeCalculation(null, false);
		}
	}

	record AgeCalculation(Integer age, boolean referenceBeforeBirth) { }
}
