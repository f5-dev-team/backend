package com.f5.scholarship_backend.domain.analysis.service;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import com.f5.scholarship_backend.domain.matching.enums.ConditionReason;
import com.f5.scholarship_backend.domain.matching.enums.EligibilityStatus;
import com.f5.scholarship_backend.domain.matching.service.EligibilityEvaluator;
import com.f5.scholarship_backend.domain.matching.service.NumericConditionMatcher;
import com.f5.scholarship_backend.domain.scholarship.entity.ScholarshipCondition;
import com.f5.scholarship_backend.domain.student.config.StudentProfileProperties;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import tools.jackson.databind.json.JsonMapper;
import static org.assertj.core.api.Assertions.assertThat;

class DepartmentMatchingTest {
	private final JsonMapper json = JsonMapper.builder().build();
	private final AnalysisResultEvaluator evaluator = new AnalysisResultEvaluator(
			new NumericConditionMatcher(), new EligibilityEvaluator(), json,
			new StudentProfileProperties(Map.of("CS", 4, "EE", 4),
					Map.of("CS", List.of("컴퓨터공학과", "융합전공"), "EE", List.of("전자공학과", "융합전공"))));

	@ParameterizedTest
	@CsvSource(delimiter = '|', textBlock = """
			"CS" | EQ | "컴퓨터공학과" | ELIGIBLE |
			"CS" | EQ | " CS " | ELIGIBLE |
			"EE" | EQ | "컴퓨터공학과" | INELIGIBLE | CONDITION_NOT_MET
			"CS" | IN | ["전자공학과","CS"] | ELIGIBLE |
			"CS" | IN | ["EE","전자공학과"] | INELIGIBLE | CONDITION_NOT_MET
			null | EQ | "컴퓨터공학과" | NEEDS_REVIEW | PROFILE_VALUE_MISSING
			"OLD_CODE" | EQ | "컴퓨터공학과" | NEEDS_REVIEW | UNSUPPORTED_RULE
			"CS" | EQ | "융합전공" | NEEDS_REVIEW | UNSUPPORTED_RULE
			"CS" | IN | ["CS","미등록 학과"] | NEEDS_REVIEW | UNSUPPORTED_RULE
			"CS" | IN | [] | NEEDS_REVIEW | UNSUPPORTED_RULE
			"CS" | IN | ["CS", 1] | NEEDS_REVIEW | UNSUPPORTED_RULE
			"CS" | EQ | "컴퓨터공학과 제외" | NEEDS_REVIEW | UNSUPPORTED_RULE
			"CS" | TEXT | null | NEEDS_REVIEW | UNSUPPORTED_RULE
			""")
	void evaluatesOnlyUnambiguousDepartmentConditions(String actual, String operator, String expected,
			EligibilityStatus status, ConditionReason reason) {
		var condition = new ScholarshipCondition(1, 1, "department", operator, expected, "대상 학과", true,
				null, null, null, null, null);
		var result = evaluator.evaluate(json.readTree("{\"departmentCode\":" + actual + "}"),
				List.of(condition), true, Instant.EPOCH, null, null, ignored -> false);

		assertThat(result.status()).isEqualTo(status);
		if (status == EligibilityStatus.NEEDS_REVIEW) {
			assertThat(result.unresolved()).singleElement().satisfies(detail -> assertThat(detail.reasonCode()).isEqualTo(reason));
		} else if (status == EligibilityStatus.INELIGIBLE) {
			assertThat(result.unmet()).singleElement().satisfies(detail -> {
				assertThat(detail.reasonCode()).isEqualTo(reason);
				assertThat(detail.actualValue()).isEqualTo(json.readTree(actual));
			});
		}
	}
}
