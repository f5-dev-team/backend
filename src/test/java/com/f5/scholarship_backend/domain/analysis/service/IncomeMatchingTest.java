package com.f5.scholarship_backend.domain.analysis.service;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import com.f5.scholarship_backend.domain.matching.enums.ConditionReason;
import com.f5.scholarship_backend.domain.matching.enums.EligibilityStatus;
import com.f5.scholarship_backend.domain.matching.service.EligibilityEvaluator;
import com.f5.scholarship_backend.domain.matching.service.NumericConditionMatcher;
import com.f5.scholarship_backend.domain.scholarship.entity.ScholarshipCondition;
import com.f5.scholarship_backend.domain.student.config.ResidenceCodeCatalog;
import com.f5.scholarship_backend.domain.student.config.StudentProfileProperties;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import tools.jackson.databind.json.JsonMapper;
import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertTimeoutPreemptively;

class IncomeMatchingTest {
	private final JsonMapper json = JsonMapper.builder().build();
	private final AnalysisResultEvaluator evaluator = new AnalysisResultEvaluator(
			new NumericConditionMatcher(), new EligibilityEvaluator(), json,
			new StudentProfileProperties(Map.of("CS", 4), Map.of()), new ResidenceCodeCatalog());

	IncomeMatchingTest() throws java.io.IOException { }

	@ParameterizedTest
	@CsvSource(delimiter = '|', textBlock = """
			2026 | 2 | TEN_BRACKETS | 4 | CALCULATED | LTE | 4 | 2026년 2학기 학자금 지원구간 4구간 이하 | ELIGIBLE |
			2026 | 2 | TEN_BRACKETS | 3 | CALCULATED | LTE | 8 | (2026-2학기 기준) 한국장학재단 소득분위 8분위 이내 | ELIGIBLE |
			2026 | 2 | TEN_BRACKETS | 9 | CALCULATED | LTE | 8 | (2026-2학기 기준) 한국장학재단 소득분위 8분위 이내 | INELIGIBLE | CONDITION_NOT_MET
			2026 | 2 | TEN_BRACKETS | 8 | CALCULATED | LTE | 8 | (2026-2학기 기준) 한국장학재단 소득분위 8분위 이내 | ELIGIBLE |
			2026 | 1 | TEN_BRACKETS | 3 | CALCULATED | LTE | 8 | (2026-2학기 기준) 한국장학재단 소득분위 8분위 이내 | NEEDS_REVIEW | UNSUPPORTED_RULE
			2026 | 2 | TEN_BRACKETS | 3 | CALCULATED | LTE | 6 | 한국장학재단 소득분위 6분위 이내 승인자 (2026-2학기 기준) | ELIGIBLE |
			2026 | 2 | TEN_BRACKETS | 3 | CALCULATED | LTE | 6 | 한국장학재단 소득분위 6분위 이내 승인자 (2026-2학기). | ELIGIBLE |
			2026 | 2 | TEN_BRACKETS | 3 | CALCULATED | LTE | 6 | 한국장학재단 소득분위 6분위 이내 2026년 2학기。 | ELIGIBLE |
			2026 | 2 | TEN_BRACKETS | 3 | CALCULATED | LTE | 6 | 한국장학재단 소득분위 6분위 이내 (2026-2학기 | NEEDS_REVIEW | UNSUPPORTED_RULE
			2026 | 2 | TEN_BRACKETS | 3 | CALCULATED | LTE | 4 | 2027-1학기 재학생으로서 2026-2학기 한국장학재단 소득분위 4분위 이내 | ELIGIBLE |
			2026 | 2 | TEN_BRACKETS | 3 | CALCULATED | LTE | 8 | 2026년 2학기 학자금 지원 소득구간 8구간 이내 | ELIGIBLE |
			2026 | 2 | TEN_BRACKETS | 3 | CALCULATED | LTE | 9 | 2026-2학기 학자금지원구간이9구간이하인대학생 | ELIGIBLE |
			2026 | 2 | TEN_BRACKETS | 9 | CALCULATED | LTE | 9 | 2026-2학기 학자금지원구간 9구간까지 선발 가능 | ELIGIBLE |
			2026 | 2 | TEN_BRACKETS | 3 | CALCULATED | LTE | 9 | 학자금지원구간 9구간까지 선발 가능 | NEEDS_REVIEW | UNSUPPORTED_RULE
			2026 | 2 | TEN_BRACKETS | 3 | CALCULATED | LTE | 9 | 학자금지원구간이9구간이하인대학생 | NEEDS_REVIEW | UNSUPPORTED_RULE
			2026 | 2 | TEN_BRACKETS | 3 | CALCULATED | LTE | 8 | 2026-1학기 또는 2026-2학기 소득분위 8분위 이내 | NEEDS_REVIEW | UNSUPPORTED_RULE
			2026 | 2 | TEN_BRACKETS | 3 | CALCULATED | LTE | 8 | 2026-2학기 소득분위 8분위 이내 (2026-1학기 기준) | NEEDS_REVIEW | UNSUPPORTED_RULE
			2026 | 2 | TEN_BRACKETS | 3 | CALCULATED | LTE | 8 | 소득분위 8분위 이내인 학생은 선발 제외 (2026-2학기 기준) | NEEDS_REVIEW | UNSUPPORTED_RULE
			2026 | 2 | TEN_BRACKETS | 3 | CALCULATED | GTE | 8 | (2026-2학기 기준) 한국장학재단 소득분위 8분위 이내 | NEEDS_REVIEW | UNSUPPORTED_RULE
			2026 | 2 | TEN_BRACKETS | 5 | CALCULATED | LTE | 4 | 2026년 2학기 4구간 이하 | INELIGIBLE | CONDITION_NOT_MET
			2026 | 2 | TEN_BRACKETS | 10 | CALCULATED | GTE | 10 | 2026년 2학기 10구간 이상 | ELIGIBLE |
			2026 | 2 | TEN_BRACKETS | 1 | CALCULATED | IN | [1,2] | 2026년 2학기 1·2구간 | ELIGIBLE |
			2027 | 1 | FIVE_GROUPS | 나 | CALCULATED | EQ | "나" | 2027년 1학기 나 그룹 | ELIGIBLE |
			2027 | 1 | FIVE_GROUPS | 라 | CALCULATED | IN | ["가","나"] | 2027년 1학기 가 또는 나 그룹 | INELIGIBLE | CONDITION_NOT_MET
			2026 | 1 | TEN_BRACKETS | 4 | CALCULATED | LTE | 4 | 2026년 2학기 4구간 이하 | NEEDS_REVIEW | UNSUPPORTED_RULE
			2027 | 1 | FIVE_GROUPS | 가 | CALCULATED | LTE | 4 | 2026년 2학기 4구간 이하 | NEEDS_REVIEW | UNSUPPORTED_RULE
			2026 | 2 | FIVE_GROUPS | 가 | CALCULATED | LTE | 4 | 2026년 2학기 4구간 이하 | NEEDS_REVIEW | UNSUPPORTED_RULE
			2026 | 2 | TEN_BRACKETS | 4 | CALCULATED | LTE | 4 | 학자금 지원구간 4구간 이하 | NEEDS_REVIEW | UNSUPPORTED_RULE
			2026 | 2 | TEN_BRACKETS | 4 | CALCULATED | LTE | 4 | 2026년 2학기 8구간 이하 | NEEDS_REVIEW | UNSUPPORTED_RULE
			2026 | 2 | TEN_BRACKETS | 4 | CALCULATED | LTE | 4 | 2026년 2학기 4구간 이하 또는 차상위계층 | NEEDS_REVIEW | UNSUPPORTED_RULE
			2026 | 2 | TEN_BRACKETS | 4 | CALCULATED | LTE | 4 | 2026년 2학기 4구간 이하, 단 휴학생 제외 | NEEDS_REVIEW | UNSUPPORTED_RULE
			2026 | 2 | TEN_BRACKETS | 4 | NOT_CALCULATED | LTE | 4 | 2026년 2학기 4구간 이하 | NEEDS_REVIEW | PROFILE_VALUE_MISSING
			2026 | 2 | TEN_BRACKETS | 4 | UNKNOWN | LTE | 4 | 2026년 2학기 4구간 이하 | NEEDS_REVIEW | PROFILE_VALUE_MISSING
			""")
	void comparesTheSameTermAndScale(int year, int semester, String scale, String bracket, String incomeStatus,
			String operator, String expected, String quote, EligibilityStatus status, ConditionReason reason) {
		String profile = """
				{"incomeAssessment":{"year":%d,"semester":%d,"scale":"%s","bracket":"%s","status":"%s"}}
				""".formatted(year, semester, scale, bracket, incomeStatus);
		assertResult(evaluate(profile, "incomeBracket", operator, expected, quote), status, reason);
	}

	@ParameterizedTest
	@CsvSource(delimiter = '|', textBlock = """
			"BASIC_LIVELIHOOD" | 국민기초생활보장 수급자 | ELIGIBLE |
			"NEAR_POOR" | 차상위계층 | ELIGIBLE |
			"NEAR_POOR" | 기초생활수급자 | INELIGIBLE | CONDITION_NOT_MET
			"NONE" | 차상위계층 | INELIGIBLE | CONDITION_NOT_MET
			"UNKNOWN" | 차상위계층 | NEEDS_REVIEW | PROFILE_VALUE_MISSING
			null | 기초생활수급자 | NEEDS_REVIEW | PROFILE_VALUE_MISSING
			"BASIC_LIVELIHOOD" | 기초생활수급자 제외 | NEEDS_REVIEW | UNSUPPORTED_RULE
			"NEAR_POOR" | 차상위계층 또는 소득 4구간 이하 | NEEDS_REVIEW | UNSUPPORTED_RULE
			"NONE" | 학과장 추천 필요 | NEEDS_REVIEW | UNSUPPORTED_RULE
			""")
	void treatsWelfareEligibilityAsItsOwnCondition(String special, String quote, EligibilityStatus status, ConditionReason reason) {
		String profile = "{\"specialEligibility\":" + special + "}";
		for (String field : List.of("other", "incomeBracket")) {
			assertResult(evaluate(profile, field, "TEXT", null, quote), status, reason);
		}
	}

	@Test
	void handlesLongWhitespaceBeforeTrailingTerm() {
		String whitespace = " \t\n\u00A0".repeat(4_096);
		String criterion = "학자금지원구간 6구간 이내" + whitespace;
		var expected = json.readTree("6");

		assertTimeoutPreemptively(Duration.ofSeconds(2), () -> {
			assertThat(IncomeRule.fromQuote(criterion + "(2026-2학기 기준)", "LTE", expected)).isPresent();
			assertThat(IncomeRule.fromQuote(criterion + "(2026-3학기 기준)", "LTE", expected)).isEmpty();
		});
	}

	private AnalysisResultEvaluator.Result evaluate(String profile, String field, String operator, String expected, String quote) {
		var condition = new ScholarshipCondition(1, 1, field, operator, expected, quote, true, quote, null, null, null, null);
		return evaluator.evaluate(json.readTree(profile), List.of(condition), true, Instant.EPOCH, null, null, null, ignored -> false);
	}

	private static void assertResult(AnalysisResultEvaluator.Result result, EligibilityStatus status, ConditionReason reason) {
		assertThat(result.status()).isEqualTo(status);
		if (status == EligibilityStatus.NEEDS_REVIEW) {
			assertThat(result.unresolved()).singleElement().satisfies(detail -> assertThat(detail.reasonCode()).isEqualTo(reason));
		} else if (status == EligibilityStatus.INELIGIBLE) {
			assertThat(result.unmet()).singleElement().satisfies(detail -> {
				assertThat(detail.reasonCode()).isEqualTo(reason);
				assertThat(detail.gap()).isNull();
			});
		}
	}
}
