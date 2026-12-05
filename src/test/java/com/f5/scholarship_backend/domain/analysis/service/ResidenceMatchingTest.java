package com.f5.scholarship_backend.domain.analysis.service;

import java.io.IOException;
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

class ResidenceMatchingTest {
	private static final String SEONGNAM = "{\"status\":\"REGISTERED\",\"sidoCode\":\"41\",\"sigunguCode\":\"41135\"}";
	private final JsonMapper json = JsonMapper.builder().build();
	private final AnalysisResultEvaluator evaluator;

	ResidenceMatchingTest() throws IOException {
		evaluator = new AnalysisResultEvaluator(new NumericConditionMatcher(), new EligibilityEvaluator(), json,
				new StudentProfileProperties(Map.of("CS", 4), Map.of()), new ResidenceCodeCatalog());
	}

	@ParameterizedTest
	@CsvSource(delimiter = '|', textBlock = """
			EQ | "경기도" | 경기도에 1년 이상 주민등록이 되어 있는 자 | ELIGIBLE |
			EQ | "41" | 1년 이상 경기도에 주민등록된 학생 | ELIGIBLE |
			EQ | "성남시" | 경기도 성남시에 1년 이상 주민등록 | ELIGIBLE |
			EQ | "41135" | 1년 이상 경기도 성남시 분당구에 주민등록 | ELIGIBLE |
			IN | ["경기도 성남시 분당구","서울특별시"] | 서울특별시 또는 성남시 분당구에 1년 이상 주민등록된 자 | ELIGIBLE |
			EQ | "경기도 성남시 수정구" | 경기도 성남시 수정구에 1년 이상 주민등록 | INELIGIBLE | CONDITION_NOT_MET
			EQ | "서울특별시" | 서울특별시에 1년 이상 주민등록 | INELIGIBLE | CONDITION_NOT_MET
			EQ | "중구" | 중구에 1년 이상 주민등록 | NEEDS_REVIEW | UNSUPPORTED_RULE
			EQ | "경기도" | 경기도에 2년 이상 주민등록 | NEEDS_REVIEW | UNSUPPORTED_RULE
			EQ | "경기도" | 경기도에 11년 이상 주민등록 | NEEDS_REVIEW | UNSUPPORTED_RULE
			EQ | "경기도" | 경기도 주민등록 | NEEDS_REVIEW | UNSUPPORTED_RULE
			EQ | "경기도" | 부모가 경기도에 1년 이상 주민등록 | NEEDS_REVIEW | UNSUPPORTED_RULE
			EQ | "경기도" | 공고일 기준 경기도에 1년 이상 주민등록 | NEEDS_REVIEW | UNSUPPORTED_RULE
			EQ | "경기도" | 경기도에 1년 이상 주민등록, 단 휴학생 제외 | NEEDS_REVIEW | UNSUPPORTED_RULE
			EQ | "경기도" | 서울특별시에 1년 이상 주민등록 | NEEDS_REVIEW | UNSUPPORTED_RULE
			IN | ["경기도","중구"] | 경기도 또는 중구에 1년 이상 주민등록 | NEEDS_REVIEW | UNSUPPORTED_RULE
			IN | [] | 경기도에 1년 이상 주민등록 | NEEDS_REVIEW | UNSUPPORTED_RULE
			EQ | "경기도" | | NEEDS_REVIEW | UNSUPPORTED_RULE
			""")
	void evaluatesConfirmedAddressRules(String operator, String expected, String quote, EligibilityStatus status,
			ConditionReason reason) {
		assertResult(evaluate(SEONGNAM, operator, expected, quote), status, reason);
	}

	@ParameterizedTest
	@CsvSource(delimiter = '|', textBlock = """
			{"status":"NOT_REGISTERED","sidoCode":null,"sigunguCode":null} | INELIGIBLE | CONDITION_NOT_MET
			{"status":"UNKNOWN","sidoCode":null,"sigunguCode":null} | NEEDS_REVIEW | PROFILE_VALUE_MISSING
			{"status":"REGISTERED","sidoCode":"41","sigunguCode":"11140"} | NEEDS_REVIEW | PROFILE_VALUE_MISSING
			{"status":"REGISTERED","sidoCode":"41","sigunguCode":"41999"} | NEEDS_REVIEW | PROFILE_VALUE_MISSING
			null | NEEDS_REVIEW | PROFILE_VALUE_MISSING
			""")
	void distinguishesAbsentAndUnconfirmedAddresses(String residence, EligibilityStatus status, ConditionReason reason) {
		assertResult(evaluate(residence, "EQ", "\"경기도\"", "경기도에 1년 이상 주민등록"), status, reason);
	}

	@ParameterizedTest
	@CsvSource(delimiter = '|', textBlock = """
			{"status":"REGISTERED","sidoCode":"11","sigunguCode":"11140"} | ELIGIBLE |
			{"status":"REGISTERED","sidoCode":"26","sigunguCode":"26110"} | INELIGIBLE | CONDITION_NOT_MET
			""")
	void distinguishesDistrictsWithTheSameName(String residence, EligibilityStatus status, ConditionReason reason) {
		assertResult(evaluate(residence, "EQ", "\"서울특별시 중구\"", "서울특별시 중구에 1년 이상 주민등록"),
				status, reason);
	}

	private AnalysisResultEvaluator.Result evaluate(String residence, String operator, String expected, String quote) {
		var condition = new ScholarshipCondition(1, 1, "residenceAddress", operator, expected, "주소지 기준", true,
				quote, null, null, null, null);
		var profile = json.readTree("{\"residence\":" + residence + "}");
		return evaluator.evaluate(profile, List.of(condition), true, Instant.EPOCH, null, null, null, ignored -> false);
	}

	private static void assertResult(AnalysisResultEvaluator.Result result, EligibilityStatus status, ConditionReason reason) {
		assertThat(result.status()).isEqualTo(status);
		if (status == EligibilityStatus.NEEDS_REVIEW) {
			assertThat(result.unresolved()).singleElement().satisfies(detail -> assertThat(detail.reasonCode()).isEqualTo(reason));
		} else if (status == EligibilityStatus.INELIGIBLE) {
			assertThat(result.unmet()).singleElement().satisfies(detail -> assertThat(detail.reasonCode()).isEqualTo(reason));
		}
	}
}
