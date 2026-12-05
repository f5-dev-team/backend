package com.f5.scholarship_backend.domain.analysis.service;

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
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import tools.jackson.databind.json.JsonMapper;
import static org.assertj.core.api.Assertions.assertThat;

class DepartmentMatchingTest {
	private final JsonMapper json = JsonMapper.builder().build();
	private final AnalysisResultEvaluator evaluator = new AnalysisResultEvaluator(
			new NumericConditionMatcher(), new EligibilityEvaluator(), json,
			new StudentProfileProperties(Map.of("CS", 4, "EE", 4, "GAME_VIDEO", 4),
					Map.of("CS", List.of("컴퓨터공학과", "융합전공"), "EE", List.of("전자공학과", "융합전공"),
							"GAME_VIDEO", List.of("게임·영상학과"))), new ResidenceCodeCatalog());

	DepartmentMatchingTest() throws java.io.IOException { }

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
		var value = json.readTree(expected);
		String description = value.isArray()
				? value.valueStream().map(node -> node.isString() ? node.asString().strip() : node.toString())
						.collect(java.util.stream.Collectors.joining(", "))
				: value.isString() ? value.asString().strip() : "대상 학과";
		var result = evaluate(actual, operator, expected, description, null);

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

	@ParameterizedTest
	@CsvSource(delimiter = '|', textBlock = """
			"CS" | EQ | "CS" | 컴퓨터공학과 제외 | NEEDS_REVIEW
			"EE" | EQ | "CS" | 컴퓨터공학과 제외 | NEEDS_REVIEW
			null | EQ | "CS" | 컴퓨터공학과 3학년 이상 | NEEDS_REVIEW
			"CS" | EQ | "CS" | 컴퓨터공학과 재학생. 단, 복수전공자는 제외 | NEEDS_REVIEW
			"CS" | EQ | "CS" | 컴퓨터공학과 또는 전자공학과 | NEEDS_REVIEW
			"CS" | IN | ["CS","EE"] | 컴퓨터공학과 또는 전자공학과 중 지도교수 추천자 | NEEDS_REVIEW
			"CS" | IN | ["CS","EE"] | 지원 대상: 컴퓨터공학과 또는 전자공학과 재학생 | ELIGIBLE
			"CS" | EQ | "CS" | 컴퓨터공학과 소속 학생 | ELIGIBLE
			"GAME_VIDEO" | EQ | "GAME_VIDEO" | 게임·영상학과 재학생 | ELIGIBLE
			"GAME_VIDEO" | IN | ["GAME_VIDEO","EE"] | 게임·영상학과 또는 전자공학과 재학생 | ELIGIBLE
			"EE" | IN | ["GAME_VIDEO","EE"] | 게임·영상학과, 전자공학과 재학생 | ELIGIBLE
			"EE" | IN | ["GAME_VIDEO","EE"] | 게임·영상학과, 전자공학과·미등록학과 재학생 | NEEDS_REVIEW
			"GAME_VIDEO" | IN | ["GAME_VIDEO","EE"] | 게임·영상학과 또는 전자공학과 중 지도교수 추천자 | NEEDS_REVIEW
			"CS" | IN | ["CS","EE"] | 컴퓨터공학과·전자공학과 재학생 | ELIGIBLE
			""")
	void verifiesTheFullSourceTextBeforeComparing(String actual, String operator, String expected, String quote,
			EligibilityStatus status) {
		var result = evaluate(actual, operator, expected, "컴퓨터공학과", quote);

		assertThat(result.status()).isEqualTo(status);
		assertThat(evaluate(actual, operator, expected, quote, null).status()).isEqualTo(status);
		if (status == EligibilityStatus.NEEDS_REVIEW) {
			assertThat(result.unresolved()).singleElement()
					.satisfies(detail -> assertThat(detail.reasonCode()).isEqualTo(ConditionReason.UNSUPPORTED_RULE));
			assertThat(result.unmet()).isEmpty();
		}
	}

	private AnalysisResultEvaluator.Result evaluate(String actual, String operator, String expected,
			String description, String sourceQuote) {
		var condition = new ScholarshipCondition(1, 1, "department", operator, expected, description, true,
				sourceQuote, null, null, null, null);
		return evaluator.evaluate(json.readTree("{\"departmentCode\":" + actual + "}"),
				List.of(condition), true, Instant.EPOCH, null, null, null, ignored -> false);
	}
}
