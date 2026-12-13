package com.f5.scholarship_backend.domain.analysis.service;

import java.math.BigDecimal;
import java.math.BigInteger;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.Predicate;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import com.f5.scholarship_backend.domain.analysis.dto.ConditionResult;
import com.f5.scholarship_backend.domain.analysis.enums.ApplicationPeriodStatus;
import com.f5.scholarship_backend.domain.matching.enums.ConditionReason;
import com.f5.scholarship_backend.domain.matching.enums.ConditionStatus;
import com.f5.scholarship_backend.domain.matching.enums.EligibilityStatus;
import com.f5.scholarship_backend.domain.matching.enums.NumericOperator;
import com.f5.scholarship_backend.domain.matching.model.ConditionEvaluation;
import com.f5.scholarship_backend.domain.matching.service.EligibilityEvaluator;
import com.f5.scholarship_backend.domain.matching.service.NumericConditionMatcher;
import com.f5.scholarship_backend.domain.scholarship.entity.ScholarshipCondition;
import com.f5.scholarship_backend.domain.student.config.ResidenceCodeCatalog;
import com.f5.scholarship_backend.domain.student.config.StudentProfileProperties;
import com.f5.scholarship_backend.domain.student.dto.StudentProfileSaveRequest.SpecialEligibility;
import com.f5.scholarship_backend.domain.student.enums.Campus;
import com.f5.scholarship_backend.domain.student.enums.EnrollmentStatus;
import com.f5.scholarship_backend.domain.student.enums.Gender;
import com.f5.scholarship_backend.domain.student.enums.NationalityType;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

@Component
class AnalysisResultEvaluator {
	private static final BigDecimal GPA_MAX = new BigDecimal("4.5");
	private static final String DECIMAL = "[0-9]+(?:\\.[0-9]+)?";
	private static final String AGE = "age";
	private static final String DEPARTMENT = "department";
	private static final String ENROLLMENT = "enrollmentStatus";
	private static final String NATIONALITY = "nationalityType";
	private static final Pattern UNRESTRICTED_MAJOR = Pattern.compile("(?:전공|학과)\\s*(?:은|는)?\\s*무관(?:하다|합니다)?");
	private static final Pattern OPEN_ENROLLMENT = Pattern.compile(
			"(?<korean>대한민국\\s*국적(?:의)?\\s*)?대학\\s*재학생\\s*[,，·ㆍ]\\s*휴학생"
			+ "\\s*[,，·ㆍ]\\s*졸업\\s*예정자\\s*(?:또는|및|[,，·ㆍ])\\s*졸업생"
			+ "(?:\\s*이어야\\s*한다)?(?:\\s*(?<unrestrictedMajor>\\(\\s*전공\\s*무관\\s*\\)))?");
	private static final Pattern ENROLLMENT_EXCLUSION = Pattern.compile(
			"(?U)[.。]\\s+[※*•\\-\\s]*(?:대학\\s*)?(?:재학생|휴학생|졸업\\s*예정자|졸업생)"
			+ "\\s*(?:은|는|을|를)?\\s*(?:(?:지원|신청|선발)\\s*대상(?:에서)?\\s*)?제외");
	private static final String CAMPUS = "campus";
	private static final Pattern CAMPUS_TITLE_TAG = Pattern.compile("\\[(글로벌|메디컬|공통)\\]");
	private static final String INCOME_BRACKET = "incomeBracket";
	private static final String RESIDENCE = "residenceAddress";
	private static final Pattern SIMPLE_DEPARTMENT_TARGET = Pattern.compile(
			"(?U)\\s*(?:(?:지원\\s*대상(?:\\s*학과)?|대상\\s*학과|학과)\\s*[:：]\\s*)?"
			+ "(?<names>.+?)(?:\\s*(?:소속\\s*)?(?:재학생|학생))?\\s*[.。]?\\s*");
	private static final Pattern DEPARTMENT_ALTERNATIVES = Pattern.compile("(?U)\\s*[,，/]\\s*|\\s+(?:또는|혹은)\\s+");
	private static final Pattern DEPARTMENT_MIDDLE_DOT = Pattern.compile("[·ㆍ]");
	private static final String NOTICE_HEADING = "(?:(?:지원|모집)\\s*안내(?:\\s*[:：]\\s*|\\s+))?";
	private static final Pattern SCOPED_DEPARTMENT_SPECIALIZATION = Pattern.compile(
			"(?U)\\s*" + NOTICE_HEADING + "(?:공고\\s*전체|모든\\s*근로지)\\s*(?:공통|필수)\\s*"
			+ "(?:지원\\s*)?(?:자격|조건|대상)\\s*[:：]\\s*(?<department>[\\p{L}\\d·ㆍ ]+)\\s*"
			+ "\\(\\s*[\\p{L}\\d·ㆍ ]+전공\\s*\\)\\s*만\\s*(?:선발|지원\\s*가능)\\s*[.。]?\\s*");
	private static final Pattern DEPARTMENT_EXCEPTION_NOTICE = Pattern.compile(
			"(?U)(?:\\A|[.。]\\s+)[\\s※*•]*(?:단(?:[\\s,，:：]|\\z)|다만|예외|또는|혹은)");
	private static final Pattern ALTERNATIVE_DEPARTMENT_ELIGIBILITY = Pattern.compile(
			"(?U)(?:추천자|추천을\\s*받은\\s*(?:자|학생)|(?:학과|전공)\\s*(?:와|과|에)?\\s*"
			+ "(?:관계\\s*없이|상관\\s*없이|무관(?:하게)?))[^.。]*(?:지원|신청|선발)\\s*(?:이\\s*)?(?:가능|할\\s*수\\s*있)");
	private static final String VOLUNTEER_HOURS = "volunteerHours";
	private static final BigDecimal MINUTES_PER_HOUR = BigDecimal.valueOf(60);
	private static final BigInteger THREE = BigInteger.valueOf(3);
	private static final Pattern CUMULATIVE_VOLUNTEER_MINIMUM = Pattern.compile(
			"(?:(?:누적|총)\\s*봉사(?:\\s*활동)?(?:\\s*시간)?"
			+ "|봉사(?:\\s*활동)?(?:\\s*시간)?\\s*(?:누적|총))"
			+ "\\s*(?:(?:은|는|[:：])\\s*)?(" + DECIMAL + ")\\s*시간\\s*이상\\s*[.。]?");
	private static final Pattern GPA_SCALE = Pattern.compile(
			"(?<![0-9.])(" + DECIMAL + ")\\s*(?:점\\s*)?(?:만점(?:\\s*기준)?|기준)"
			+ "|만점\\s*[:：]?\\s*(" + DECIMAL + ")(?![0-9.])");
	private static final String GPA_RELATION = "(?<relation>이상|이하|(?:와|과)?\\s*(?:동일|일치))";
	private static final String THRESHOLD = "(?<threshold>" + DECIMAL + ")\\s*(?:점\\s*)?" + GPA_RELATION;
	private static final String GPA_PERIOD = "직전\\s*학기|전체|누적";
	private static final String GPA_LABEL = "(?:성적\\s*)?(?:평점\\s*평균|평균\\s*평점|평점|성적|GPA)";
	private static final String GPA_LABEL_END = "\\s*(?:(?:이|가|은|는|[:：])\\s*)?";
	private static final String GPA_SUBJECT = "\\s*(?:인\\s*(?:자|학생|재학생)|이어야\\s*합니다)?\\s*";
	private static final String GPA_RATIO_SCORE = "(?<![0-9./])(?<threshold>" + DECIMAL + ")\\s*/\\s*"
			+ "(?<scale>" + DECIMAL + ")\\s*(?:점\\s*)?" + GPA_RELATION;
	private static final Pattern GPA_RATIO = Pattern.compile("(?U)" + GPA_RATIO_SCORE);
	private static final Pattern GPA_RATIO_CLAUSE = Pattern.compile(
			"(?U)\\s*(?:(?<period>" + GPA_PERIOD + ")\\s*)?(?:" + GPA_LABEL + GPA_LABEL_END + ")?"
			+ GPA_RATIO_SCORE + GPA_SUBJECT
			+ "(?:\\(\\s*(?:(?<otherScale>" + DECIMAL + ")\\s*(?:점\\s*)?만점\\s*기준\\s*"
			+ "(?<otherThreshold>" + DECIMAL + ")|(?<otherRatioThreshold>" + DECIMAL + ")\\s*/\\s*"
			+ "(?<otherRatioScale>" + DECIMAL + "))\\s*(?:점\\s*)?(?<otherRelation>이상|이하)\\s*\\))?"
			+ "\\s*[.。]?\\s*");
	private static final Pattern GPA_COMMA_SEPARATED_SCALES = Pattern.compile(
			"(?U)\\s*(?:(?<period>" + GPA_PERIOD + ")\\s*)?" + GPA_LABEL + GPA_LABEL_END
			+ "(?<threshold>" + DECIMAL + ")\\s*/\\s*(?<scale>4\\.50*)\\s*(?:점\\s*)?"
			+ "(?:(?<firstRelation>이상|이하)\\s*)?[,，]\\s*"
			+ "(?<otherThreshold>" + DECIMAL + ")\\s*/\\s*4\\.30*\\s*(?:점\\s*)?"
			+ GPA_RELATION + GPA_SUBJECT + "[.。]?\\s*");
	private static final Pattern THRESHOLD_BEFORE_SCALE = Pattern.compile(
			"(?<![0-9.])" + THRESHOLD + GPA_SUBJECT + "(?:\\(|\\[)?\\s*\\z");
	private static final Pattern SCALE_END = Pattern.compile("\\s*(?:[)\\].,;]|\\z)");
	private static final Pattern THRESHOLD_AFTER_SCALE = Pattern.compile(
			"\\s*(?:으로\\s*)?(?:[:：,)]\\s*)?(?:(?:(?:" + GPA_PERIOD + ")\\s*)?" + GPA_LABEL
			+ GPA_LABEL_END + ")?" + THRESHOLD + GPA_SUBJECT + "(?=[()\\[\\].。]|\\z)");
	private static final Pattern GPA_OTHER_BASIS = Pattern.compile("백분위|백점|환산");
	private static final Pattern GPA_COMPLEX_RULE = Pattern.compile("또는|혹은|거나|예외|제외|추천|미충족");
	private static final Pattern GPA_ALTERNATIVE_SUFFIX = Pattern.compile(
			GPA_SUBJECT + "(?:[.,，。;(]\\s*)?(?:[※*†‡]\\s*)*"
			+ "(?:또는|혹은|이거나|거나|다만|단(?=\\s|[,，:：]))");
	private static final Pattern NOTICE_WHITESPACE = Pattern.compile("(?U)\\s+");
	private static final Pattern GACHON_BOARD_POST = Pattern.compile(
			"https://(?:www\\.)?gachon\\.ac\\.kr(?::443)?/bbs/kor/478/[0-9]+/artclView\\.do(?:[?#].*)?",
			Pattern.CASE_INSENSITIVE);
	private static final Pattern OTHER_SCHOOL_GPA = Pattern.compile(
			"(?:타\\s*(?:대학(?:교)?|학교)|다른\\s*(?:대학(?:교)?|학교)|전적\\s*대(?:학(?:교)?)?"
			+ "|(?<![가-힣])(?!가천대학교)[가-힣]{2,}대학교)\\s*"
			+ "(?:의\\s*|에서\\s*(?:(?:취득|이수)\\s*한|받은)\\s*)?"
			+ "(?:(?:" + GPA_PERIOD + ")\\s*)?(?:" + GPA_LABEL + "|학점)");
	private static final Pattern GACHON_GPA_THRESHOLD = Pattern.compile(
			"\\s*(?:(?<school>가천대(?:학교)?\\s*(?:의\\s*)?(?:성적증명서\\s*기준\\s*)?)|본교\\s*(?:의\\s*)?)?"
			+ "(?:(?<period>" + GPA_PERIOD + ")\\s*)?" + GPA_LABEL + GPA_LABEL_END
			+ THRESHOLD + GPA_SUBJECT + "[.。]?\\s*");

	private final NumericConditionMatcher matcher;
	private final EligibilityEvaluator evaluator;
	private final JsonMapper json;
	private final StudentProfileProperties profileProperties;
	private final ResidenceCodeCatalog residenceCodes;

	AnalysisResultEvaluator(NumericConditionMatcher matcher, EligibilityEvaluator evaluator, JsonMapper json,
			StudentProfileProperties profileProperties, ResidenceCodeCatalog residenceCodes) {
		this.matcher = matcher;
		this.evaluator = evaluator;
		this.json = json;
		this.profileProperties = profileProperties;
		this.residenceCodes = residenceCodes;
	}

	Result evaluate(JsonNode profile, List<ScholarshipCondition> conditions, boolean requirementsComplete, Instant acceptedAt,
			Instant startAt, Instant endAt, NoticeSource noticeSource, Predicate<ScholarshipCondition> verifiedBodyQuote) {
		return evaluate(profile, conditions, requirementsComplete, acceptedAt, startAt, endAt, noticeSource,
				verifiedBodyQuote, null);
	}

	Result evaluate(JsonNode profile, List<ScholarshipCondition> conditions, boolean requirementsComplete, Instant acceptedAt,
			Instant startAt, Instant endAt, NoticeSource noticeSource, Predicate<ScholarshipCondition> verifiedBodyQuote,
			String title) {
		var evaluations = new ArrayList<ConditionEvaluation>();
		var evidence = new ArrayList<EvaluatedCondition>();
		var unmet = new ArrayList<ConditionResult>();
		var unresolved = new ArrayList<ConditionResult>();
		var enrollmentDecisions = verifiedEnrollmentDecisions(profile, conditions, noticeSource, verifiedBodyQuote);
		boolean hasEligibilityCondition = false;
		for (var condition : conditions) {
			JsonNode actual = profile.path(switch (condition.getFieldName()) {
				case VOLUNTEER_HOURS -> "volunteerMinutes";
				case DEPARTMENT -> "departmentCode";
				default -> condition.getFieldName();
			});
			boolean unrestrictedMajor = DEPARTMENT.equals(condition.getFieldName())
					&& hasUnrestrictedMajor(verifiedTextStatement(condition, noticeSource, verifiedBodyQuote));
			hasEligibilityCondition |= !unrestrictedMajor;
			var evaluation = switch (condition.getFieldName()) {
				case AGE -> evaluateAge(condition, profile.path("birthDate"), verifiedBodyQuote);
				case INCOME_BRACKET -> "TEXT".equals(condition.getOperator())
						? evaluateSpecialEligibility(condition, profile.path("specialEligibility"))
						: evaluateIncome(condition, profile.path("incomeAssessment"));
				case RESIDENCE -> evaluateResidence(condition, profile.path("residence"));
				case DEPARTMENT -> unrestrictedMajor
						? new EvaluatedValue(actual, exactMatch(condition, true), "공고에 전공 제한이 없습니다.")
						: new EvaluatedValue(actual, evaluateDepartment(condition, actual, noticeSource, verifiedBodyQuote));
				case ENROLLMENT -> evaluateEnrollment(condition, actual, enrollmentDecisions);
				case "other" -> evaluateSpecialEligibility(condition, profile.path("specialEligibility"));
				case "cumulativeGpa", "previousSemesterGpa" ->
						new EvaluatedValue(actual, compareGpa(condition, actual, noticeSource, verifiedBodyQuote));
				default -> new EvaluatedValue(actual, evaluateCondition(condition, actual));
			};
			evaluations.add(evaluation.result());
			var detail = evaluation.result().status() == ConditionStatus.MET ? null
					: conditionResult(condition, evaluation);
			if (condition.getSourceQuote() != null && !condition.getSourceQuote().isBlank()) {
				String explanation = detail != null ? detail.message()
						: evaluation.message() != null ? evaluation.message() : "저장된 학생 정보가 공고의 조건을 충족합니다.";
				evidence.add(new EvaluatedCondition(condition, explanation));
			}
			switch (evaluation.result().status()) {
				case MET -> { }
				case NOT_MET -> unmet.add(detail);
				case NEEDS_REVIEW -> unresolved.add(detail);
			}
		}

		var campus = evaluateCampus(profile.path("departmentCode"), title);
		if (campus != null) {
			evaluations.add(new ConditionEvaluation(CAMPUS, true, campus.status(), null, campus.reason()));
			if (campus.status() != ConditionStatus.MET) {
				var detail = new ConditionResult(null, CAMPUS, true, campus.actualCampus(), campus.description(),
						null, null, campus.reason(), campus.message());
				(campus.status() == ConditionStatus.NOT_MET ? unmet : unresolved).add(detail);
			}
		}

		// A passing title tag cannot substitute for missing document conditions.
		var finalResult = evaluator.evaluate(evaluations, requirementsComplete && hasEligibilityCondition);
		for (ConditionReason reason : finalResult.reviewReasons()) {
			unresolved.add(new ConditionResult(null, "other", true, null, "공고 자격조건 확인",
					null, null, reason, "저장된 자격조건을 확인할 수 없습니다."));
		}
		return new Result(finalResult.status(), periodAt(acceptedAt, startAt, endAt),
				campus == null ? List.of(summary(finalResult.status())) : List.of(summary(finalResult.status()), campus.message()),
				unmet, unresolved, evidence);
	}

	private CampusDecision evaluateCampus(JsonNode departmentCode, String title) {
		if (title == null) {
			return null;
		}
		var tags = new LinkedHashSet<String>();
		var matcher = CAMPUS_TITLE_TAG.matcher(title);
		while (matcher.find()) {
			tags.add(matcher.group(1));
		}
		if (tags.isEmpty() || tags.equals(Set.of("공통"))) {
			return null;
		}
		Campus actual = departmentCode.isString()
				? profileProperties.departmentCampuses().get(departmentCode.asString()) : null;
		JsonNode actualValue = actual == null ? null : json.getNodeFactory().stringNode(actual.label());
		if (tags.size() > 1) {
			String titleTags = "[" + String.join("] [", tags) + "]";
			String affiliation = actual == null ? "학생의 소속 캠퍼스를 확인할 수 없습니다."
					: "학생 소속은 " + actual.label() + "입니다.";
			return new CampusDecision(ConditionStatus.NEEDS_REVIEW, ConditionReason.UNSUPPORTED_RULE, actualValue,
					"공고 제목 태그 " + titleTags,
					"공고 제목의 캠퍼스 태그 " + titleTags + "가 서로 다릅니다. " + affiliation + " 지원 대상 확인이 필요합니다.");
		}
		Campus expected = tags.contains("글로벌") ? Campus.GLOBAL : Campus.MEDICAL;
		String description = expected.label() + " 소속만 지원 가능";
		if (actual == null) {
			return new CampusDecision(ConditionStatus.NEEDS_REVIEW, ConditionReason.PROFILE_VALUE_MISSING, null,
					description, "공고 대상은 " + expected.label() + "이며 학생의 소속 캠퍼스 확인이 필요합니다.");
		}
		if (actual != expected) {
			return new CampusDecision(ConditionStatus.NOT_MET, ConditionReason.CONDITION_NOT_MET, actualValue,
					description, "공고 대상은 " + expected.label() + "이며 학생 소속은 " + actual.label() + "입니다.");
		}
		return new CampusDecision(ConditionStatus.MET, null, actualValue, description,
				"학생 소속 " + actual.label() + "가 공고의 캠퍼스 조건을 충족합니다.");
	}

	private record CampusDecision(ConditionStatus status, ConditionReason reason, JsonNode actualCampus,
			String description, String message) { }

	private EvaluatedValue evaluateAge(ScholarshipCondition condition, JsonNode birthDate,
			Predicate<ScholarshipCondition> verifiedBodyQuote) {
		var unknownAge = json.getNodeFactory().nullNode();
		if (!verifiedBodyQuote.test(condition)) {
			return new EvaluatedValue(unknownAge, review(condition, ConditionReason.UNSUPPORTED_RULE));
		}
		var expected = condition.getExpectedValue() == null ? unknownAge : json.readTree(condition.getExpectedValue());
		var rule = expected.isNumber()
				? AgeRule.fromQuote(condition.getSourceQuote(), condition.getOperator(), expected.decimalValue())
				: Optional.<AgeRule>empty();
		if (rule.isEmpty()) {
			return new EvaluatedValue(unknownAge, review(condition, ConditionReason.UNSUPPORTED_RULE));
		}
		var ageRule = rule.orElseThrow();
		var calculation = ageRule.ageAt(birthDate.isString() ? birthDate.asString() : null);
		if (calculation.referenceBeforeBirth()) {
			return new EvaluatedValue(unknownAge, review(condition, ConditionReason.UNSUPPORTED_RULE),
					"공고의 나이 기준 시점이 출생일보다 이전입니다. 공고의 기준을 확인해 주세요.");
		}
		Integer age = calculation.age();
		var comparison = matcher.match(age == null ? null : BigDecimal.valueOf(age), ageRule.operator(), ageRule.threshold());
		return new EvaluatedValue(age == null ? unknownAge : json.getNodeFactory().numberNode(age.intValue()),
				ConditionEvaluation.fromNumeric(condition.getConditionId(), condition.isRequired(), comparison));
	}

	private EvaluatedValue evaluateResidence(ScholarshipCondition condition, JsonNode residence) {
		var unknown = json.getNodeFactory().nullNode();
		var expected = condition.getExpectedValue();
		var targets = expected == null ? Set.<ResidenceCodeCatalog.Region>of()
				: ResidenceRule.confirmedTargets(residenceCodes,
						exactOptions(condition.getOperator(), json.readTree(expected)), condition.getSourceQuote());
		if (targets.isEmpty()) {
			return new EvaluatedValue(unknown, review(condition, ConditionReason.UNSUPPORTED_RULE));
		}
		var status = residence.path("status");
		var sido = residence.path("sidoCode");
		var sigungu = residence.path("sigunguCode");
		if (status.isString() && "NOT_REGISTERED".equals(status.asString())
				&& (sido.isNull() || sido.isMissingNode()) && (sigungu.isNull() || sigungu.isMissingNode())) {
			return new EvaluatedValue(unknown, exactMatch(condition, false), "1년 이상 주민등록된 주소지가 없습니다.");
		}
		if (!status.isString() || !"REGISTERED".equals(status.asString())
				|| !sido.isString() || !sigungu.isString() || !residenceCodes.contains(sido.asString(), sigungu.asString())) {
			return new EvaluatedValue(unknown, review(condition, ConditionReason.PROFILE_VALUE_MISSING),
					"1년 이상 주민등록된 본인 주소지 정보가 필요합니다.");
		}
		var address = residenceCodes.resolve(sigungu.asString()).orElseThrow();
		return new EvaluatedValue(json.getNodeFactory().stringNode(address.name()),
				exactMatch(condition, targets.stream().anyMatch(region -> region.includes(address))));
	}

	private EvaluatedValue evaluateIncome(ScholarshipCondition condition, JsonNode assessment) {
		var unknown = json.getNodeFactory().nullNode();
		if (condition.getExpectedValue() == null) {
			return new EvaluatedValue(unknown, review(condition, ConditionReason.UNSUPPORTED_RULE));
		}
		var parsed = IncomeRule.fromQuote(condition.getSourceQuote(), condition.getOperator(),
				json.readTree(condition.getExpectedValue()));
		if (parsed.isEmpty()) {
			return new EvaluatedValue(unknown, review(condition, ConditionReason.UNSUPPORTED_RULE));
		}
		var rule = parsed.orElseThrow();
		var bracket = assessment.path("bracket");
		var status = assessment.path("status");
		if (!status.isString() || !"CALCULATED".equals(status.asString()) || !bracket.isString()) {
			return new EvaluatedValue(unknown, review(condition, ConditionReason.PROFILE_VALUE_MISSING),
					"공고 기준에 해당하는 학생의 소득 산정 정보가 필요합니다.");
		}
		var year = assessment.path("year");
		var semester = assessment.path("semester");
		var scale = assessment.path("scale");
		if (!year.isIntegralNumber() || !year.canConvertToInt() || year.asInt() != rule.year()
				|| !semester.isIntegralNumber() || !semester.canConvertToInt() || semester.asInt() != rule.semester()
				|| !scale.isString() || !rule.scale().name().equals(scale.asString())) {
			return new EvaluatedValue(bracket, review(condition, ConditionReason.UNSUPPORTED_RULE),
					"공고와 학생의 소득 산정 학기 또는 구간 체계가 달라 확인이 필요합니다.");
		}
		Integer actual = IncomeRule.rank(bracket.asString(), rule.scale());
		return new EvaluatedValue(bracket, actual == null ? review(condition, ConditionReason.PROFILE_VALUE_MISSING)
				: exactMatch(condition, rule.matches(actual)));
	}

	private EvaluatedValue evaluateSpecialEligibility(ScholarshipCondition condition, JsonNode special) {
		var unknown = json.getNodeFactory().nullNode();
		var expected = IncomeRule.specialFromQuote(condition.getSourceQuote());
		if (!"TEXT".equals(condition.getOperator()) || condition.getExpectedValue() != null || expected.isEmpty()) {
			return new EvaluatedValue(unknown, review(condition, ConditionReason.UNSUPPORTED_RULE));
		}
		if (!isEnumName(special, SpecialEligibility.values()) || "UNKNOWN".equals(special.asString())) {
			return new EvaluatedValue(unknown, review(condition, ConditionReason.PROFILE_VALUE_MISSING),
					"학생의 기초생활수급·차상위 자격 정보가 필요합니다.");
		}
		return new EvaluatedValue(special, exactMatch(condition, expected.orElseThrow().name().equals(special.asString())));
	}

	private static String verifiedTextStatement(ScholarshipCondition condition, NoticeSource noticeSource,
			Predicate<ScholarshipCondition> verifiedBodyQuote) {
		if (!"TEXT".equals(condition.getOperator())
				|| (!DEPARTMENT.equals(condition.getFieldName()) && !ENROLLMENT.equals(condition.getFieldName()))
				|| noticeSource == null || !verifiedBodyQuote.test(condition)) {
			return "";
		}
		String statement = NOTICE_WHITESPACE.matcher(condition.getSourceQuote()).replaceAll(" ").strip()
				.replaceFirst("[.。]$", "").stripTrailing();
		return noticeSource.containsStandaloneEligibilityStatement(statement, ENROLLMENT.equals(condition.getFieldName()))
				? statement : "";
	}

	private static boolean hasUnrestrictedMajor(String statement) {
		var enrollment = OPEN_ENROLLMENT.matcher(statement);
		return UNRESTRICTED_MAJOR.matcher(statement).matches()
				|| (enrollment.matches() && enrollment.group("unrestrictedMajor") != null);
	}

	private static Map<String, EnrollmentDecision> verifiedEnrollmentDecisions(JsonNode profile,
			List<ScholarshipCondition> conditions, NoticeSource noticeSource, Predicate<ScholarshipCondition> verifiedBodyQuote) {
		var decisions = new HashMap<String, EnrollmentDecision>();
		for (var condition : conditions) {
			if (!ENROLLMENT.equals(condition.getFieldName()) || condition.getSourceDocumentId() != null) {
				continue;
			}
			String statement = verifiedTextStatement(condition, noticeSource, verifiedBodyQuote);
			var enrollment = OPEN_ENROLLMENT.matcher(statement);
			if (enrollment.matches()) {
				decisions.computeIfAbsent(enrollmentQuoteKey(statement), key ->
						decideEnrollment(profile.path(ENROLLMENT), profile.path(NATIONALITY), enrollment.group("korean") != null));
			}
		}
		return decisions;
	}

	private static String enrollmentQuoteKey(String quote) {
		return NOTICE_WHITESPACE.matcher(quote).replaceAll("").replaceFirst("[.。]$", "");
	}

	private EvaluatedValue evaluateEnrollment(ScholarshipCondition condition, JsonNode actual,
			Map<String, EnrollmentDecision> decisions) {
		if ("TEXT".equals(condition.getOperator()) && condition.getSourceQuote() != null) {
			// Equivalent attachment quotes can reuse a body decision while keeping their own IDs and evidence.
			var decision = decisions.get(enrollmentQuoteKey(condition.getSourceQuote()));
			if (decision != null) {
				return new EvaluatedValue(actual, new ConditionEvaluation(condition.getConditionId(),
						condition.isRequired(), decision.status(), null, decision.reason()), decision.message());
			}
		}
		return new EvaluatedValue(actual, evaluateCondition(condition, actual));
	}

	private static EnrollmentDecision decideEnrollment(JsonNode actual, JsonNode nationality, boolean koreanRequired) {
		if (koreanRequired) {
			if (NationalityType.FOREIGNER.name().equals(nationality.asString())) {
				return new EnrollmentDecision(ConditionStatus.NOT_MET, ConditionReason.CONDITION_NOT_MET,
						"대한민국 국적자만 지원할 수 있습니다.");
			}
			if (!NationalityType.KOREAN.name().equals(nationality.asString())) {
				return new EnrollmentDecision(ConditionStatus.NEEDS_REVIEW, ConditionReason.PROFILE_VALUE_MISSING,
						"대한민국 국적 요건을 비교하려면 학생의 국적 정보가 필요합니다.");
			}
		}
		boolean allowed = EnrollmentStatus.ENROLLED.name().equals(actual.asString())
				|| EnrollmentStatus.ON_LEAVE.name().equals(actual.asString())
				|| EnrollmentStatus.GRADUATED.name().equals(actual.asString());
		return allowed ? new EnrollmentDecision(ConditionStatus.MET, null, null)
				: new EnrollmentDecision(ConditionStatus.NEEDS_REVIEW, ConditionReason.PROFILE_VALUE_MISSING, null);
	}

	private record EnrollmentDecision(ConditionStatus status, ConditionReason reason, String message) { }

	private ConditionEvaluation evaluateCondition(ScholarshipCondition condition, JsonNode actual) {
		if ("TEXT".equals(condition.getOperator()) || condition.getExpectedValue() == null) {
			return review(condition, ConditionReason.UNSUPPORTED_RULE);
		}
		JsonNode expected = json.readTree(condition.getExpectedValue());
		return switch (condition.getFieldName()) {

			case "grade" -> compareNumber(condition, actual, expected, AnalysisResultEvaluator::isGrade);
			case VOLUNTEER_HOURS -> compareVolunteerMinimum(condition, actual, expected);
			case ENROLLMENT -> compareExact(condition, actual, expected,
					value -> isEnumName(value, EnrollmentStatus.values()));
			case "gender" -> compareExact(condition, actual, expected, value -> isEnumName(value, Gender.values()));
			case NATIONALITY -> "EQ".equals(condition.getOperator())
					? compareExact(condition, actual, expected, value -> isEnumName(value, NationalityType.values()))
					: review(condition, ConditionReason.UNSUPPORTED_RULE);
			default -> review(condition, ConditionReason.UNSUPPORTED_RULE);
		};
	}

	private ConditionEvaluation compareVolunteerMinimum(ScholarshipCondition condition, JsonNode actual, JsonNode expected) {
		String quote = condition.getSourceQuote();
		if (!"GTE".equals(condition.getOperator()) || !expected.isNumber() || expected.decimalValue().signum() < 0
				|| quote == null) {
			return review(condition, ConditionReason.UNSUPPORTED_RULE);
		}
		var minimum = CUMULATIVE_VOLUNTEER_MINIMUM.matcher(quote.strip());
		if (!minimum.matches() || new BigDecimal(minimum.group(1)).compareTo(expected.decimalValue()) != 0) {
			return review(condition, ConditionReason.UNSUPPORTED_RULE);
		}
		var comparison = matcher.match(volunteerMinutes(actual), NumericOperator.GTE,
				expected.decimalValue().multiply(MINUTES_PER_HOUR));
		return ConditionEvaluation.fromNumeric(condition.getConditionId(), condition.isRequired(), comparison);
	}

	private static BigDecimal volunteerMinutes(JsonNode value) {
		return value.isIntegralNumber() && value.canConvertToLong() && value.asLong() >= 0
				? BigDecimal.valueOf(value.asLong()) : null;
	}

	private ConditionEvaluation compareNumber(ScholarshipCondition condition, JsonNode actual, JsonNode expected,
			Predicate<JsonNode> validNumber) {
		String operator = condition.getOperator();
		if (!"GTE".equals(operator) && !"LTE".equals(operator)) {
			return compareExact(condition, actual, expected, validNumber);
		}
		if (!validNumber.test(expected)) {
			return review(condition, ConditionReason.UNSUPPORTED_RULE);
		}

		BigDecimal actualValue = validNumber.test(actual) ? actual.decimalValue() : null;
		var result = matcher.match(actualValue, NumericOperator.valueOf(operator), expected.decimalValue());
		return ConditionEvaluation.fromNumeric(condition.getConditionId(), condition.isRequired(), result);
	}

	private ConditionEvaluation evaluateDepartment(ScholarshipCondition condition, JsonNode actual, NoticeSource noticeSource,
			Predicate<ScholarshipCondition> verifiedBodyQuote) {
		String quote = condition.getSourceQuote();
		if (quote != null) {
			var target = SCOPED_DEPARTMENT_SPECIALIZATION.matcher(quote);
			if (target.matches()) {
				return compareDepartmentSpecialization(condition, actual, target.group("department"),
						noticeSource, verifiedBodyQuote);
			}
		}
		if ("TEXT".equals(condition.getOperator()) || condition.getExpectedValue() == null) {
			return review(condition, ConditionReason.UNSUPPORTED_RULE);
		}
		return compareDepartment(condition, actual, json.readTree(condition.getExpectedValue()));
	}

	private ConditionEvaluation compareDepartmentSpecialization(ScholarshipCondition condition, JsonNode actual,
			String department, NoticeSource noticeSource, Predicate<ScholarshipCondition> verifiedBodyQuote) {
		var parent = profileProperties.resolveDepartmentCode(department);
		if (parent.isEmpty() || !condition.isRequired() || noticeSource == null || !verifiedBodyQuote.test(condition)
				|| !noticeSource.containsCompleteDepartmentRestriction(condition.getSourceQuote())
				|| !supportsDepartmentSpecialization(condition, parent.orElseThrow())) {
			return review(condition, ConditionReason.UNSUPPORTED_RULE);
		}
		if (actual.isMissingNode() || actual.isNull()) {
			return review(condition, ConditionReason.PROFILE_VALUE_MISSING);
		}
		if (!actual.isString() || !profileProperties.departmentMaxGrades().containsKey(actual.asString())
				|| parent.orElseThrow().equals(actual.asString())) {
			return review(condition, ConditionReason.UNSUPPORTED_RULE);
		}
		return exactMatch(condition, false);
	}

	private boolean supportsDepartmentSpecialization(ScholarshipCondition condition, String parent) {
		if ("TEXT".equals(condition.getOperator())) {
			return true;
		}
		if (condition.getExpectedValue() == null) {
			return false;
		}
		var options = exactOptions(condition.getOperator(), json.readTree(condition.getExpectedValue()));
		return options.size() == 1 && options.get(0).isString()
				&& profileProperties.resolveDepartmentCode(options.get(0).asString()).filter(parent::equals).isPresent();
	}

	private ConditionEvaluation compareDepartment(ScholarshipCondition condition, JsonNode actual, JsonNode expected) {
		var options = exactOptions(condition.getOperator(), expected);
		if (options.isEmpty()) {
			return review(condition, ConditionReason.UNSUPPORTED_RULE);
		}
		var codes = new HashSet<String>();
		for (var option : options) {
			var code = option.isString() ? profileProperties.resolveDepartmentCode(option.asString()) : Optional.<String>empty();
			if (code.isEmpty()) {
				return review(condition, ConditionReason.UNSUPPORTED_RULE);
			}
			codes.add(code.orElseThrow());
		}
		String source = condition.getSourceQuote();
		String text = source == null || source.isBlank() ? condition.getDescription() : source;
		if (!confirmsSimpleDepartmentTarget(text, codes)) {
			return review(condition, ConditionReason.UNSUPPORTED_RULE);
		}
		if (actual.isMissingNode() || actual.isNull()) {
			return review(condition, ConditionReason.PROFILE_VALUE_MISSING);
		}
		if (!actual.isString() || !profileProperties.departmentMaxGrades().containsKey(actual.asString())) {
			return review(condition, ConditionReason.UNSUPPORTED_RULE);
		}
		return exactMatch(condition, codes.contains(actual.asString()));
	}

	// Checking the whole statement prevents an extracted name from hiding an exception or another condition.
	private boolean confirmsSimpleDepartmentTarget(String text, Set<String> expectedCodes) {
		var target = SIMPLE_DEPARTMENT_TARGET.matcher(text);
		if (!target.matches()) {
			return false;
		}
		var codes = new HashSet<String>();
		for (String alternative : DEPARTMENT_ALTERNATIVES.split(target.group("names"), -1)) {
			if (!addDepartmentCodes(alternative, codes)) {
				return false;
			}
		}
		return codes.equals(expectedCodes);
	}

	private boolean addDepartmentCodes(String alternative, Set<String> codes) {
		// A middle dot can be part of a registered name or separate two department names.
		var exactCode = profileProperties.resolveDepartmentCode(alternative);
		if (exactCode.isPresent()) {
			codes.add(exactCode.orElseThrow());
			return true;
		}
		for (String name : DEPARTMENT_MIDDLE_DOT.split(alternative, -1)) {
			var code = profileProperties.resolveDepartmentCode(name);
			if (code.isEmpty()) {
				return false;
			}
			codes.add(code.orElseThrow());
		}
		return true;
	}

	private static List<JsonNode> exactOptions(String operator, JsonNode expected) {
		return switch (operator) {
			case "EQ" -> List.of(expected);
			case "IN" -> expected.isArray() ? expected.valueStream().toList() : List.of();
			default -> List.of();
		};
	}

	private static ConditionEvaluation compareExact(ScholarshipCondition condition, JsonNode actual, JsonNode expected,
			Predicate<JsonNode> validValue) {
		var options = exactOptions(condition.getOperator(), expected);
		if (options.isEmpty() || options.stream().anyMatch(value -> !validValue.test(value))) {
			return review(condition, ConditionReason.UNSUPPORTED_RULE);
		}
		if (!validValue.test(actual)) {
			return review(condition, ConditionReason.PROFILE_VALUE_MISSING);
		}
		boolean matched = options.stream().anyMatch(option -> actual.isNumber()
				? actual.decimalValue().compareTo(option.decimalValue()) == 0 : actual.equals(option));
		return exactMatch(condition, matched);
	}

	private static ConditionEvaluation exactMatch(ScholarshipCondition condition, boolean matched) {
		return new ConditionEvaluation(condition.getConditionId(), condition.isRequired(),
				matched ? ConditionStatus.MET : ConditionStatus.NOT_MET, null,
				matched ? null : ConditionReason.CONDITION_NOT_MET);
	}

	private static ConditionEvaluation review(ScholarshipCondition condition, ConditionReason reason) {
		return new ConditionEvaluation(condition.getConditionId(), condition.isRequired(),
				ConditionStatus.NEEDS_REVIEW, null, reason);
	}

	private static boolean isGrade(JsonNode value) {
		return value.isIntegralNumber() && value.decimalValue().compareTo(BigDecimal.ONE) >= 0
				&& value.decimalValue().compareTo(BigDecimal.valueOf(65535)) <= 0;
	}

	private static boolean isGpa(JsonNode value) {
		return value.isNumber() && value.decimalValue().signum() >= 0 && value.decimalValue().compareTo(GPA_MAX) <= 0;
	}

	private ConditionEvaluation compareGpa(ScholarshipCondition condition, JsonNode actual, NoticeSource noticeSource,
			Predicate<ScholarshipCondition> verifiedBodyQuote) {
		String operator = condition.getOperator();
		if ((!"GTE".equals(operator) && !"LTE".equals(operator) && !"EQ".equals(operator))
				|| condition.getExpectedValue() == null || condition.getSourceQuote() == null) {
			return review(condition, ConditionReason.UNSUPPORTED_RULE);
		}
		JsonNode expected = json.readTree(condition.getExpectedValue());
		String quote = condition.getSourceQuote();
		if (!isGpa(expected) || GPA_OTHER_BASIS.matcher(quote).find() || GPA_COMPLEX_RULE.matcher(quote).find()) {
			return review(condition, ConditionReason.UNSUPPORTED_RULE);
		}
		boolean quoteInBody = noticeSource != null && verifiedBodyQuote.test(condition);
		if (quoteInBody && noticeSource.hasAlternativeAfter(quote)) {
			return review(condition, ConditionReason.UNSUPPORTED_RULE);
		}
		if (!hasConfirmedGpaScale(condition, expected, quote)
				&& (!quoteInBody || !usesGachonGpaDefault(condition, expected, quote, noticeSource))) {
			return review(condition, ConditionReason.UNSUPPORTED_RULE);
		}
		return compareNumber(condition, actual, expected, AnalysisResultEvaluator::isGpa);
	}

	private static boolean usesGachonGpaDefault(ScholarshipCondition condition, JsonNode expected, String quote,
			NoticeSource noticeSource) {
		if (noticeSource.conflictingBasis() || condition.getGpaScale() != null
				|| GPA_SCALE.matcher(quote).find() || GPA_RATIO.matcher(quote).find()) {
			return false;
		}
		var threshold = GACHON_GPA_THRESHOLD.matcher(quote);
		if (!threshold.matches() || !matchesThreshold(threshold, condition, expected)) {
			return false;
		}
		String period = threshold.group("period");
		if (period != null && period.startsWith("직전") != "previousSemesterGpa".equals(condition.getFieldName())) {
			return false;
		}
		if (noticeSource.gachonBoard() && period != null && "cumulativeGpa".equals(condition.getFieldName())) {
			return !OTHER_SCHOOL_GPA.matcher(noticeSource.body()).find();
		}
		return threshold.group("school") != null || noticeSource.gachonIssuer();
	}

	private static boolean hasConfirmedGpaScale(ScholarshipCondition condition, JsonNode expected, String quote) {
		BigDecimal declaredScale = condition.getGpaScale();
		if (declaredScale != null && declaredScale.compareTo(GPA_MAX) != 0) {
			return false;
		}

		String matchingQuote = NOTICE_WHITESPACE.matcher(quote).replaceAll(" ").strip();
		var paired = GPA_COMMA_SEPARATED_SCALES.matcher(matchingQuote);
		if (paired.matches()) {
			String firstRelation = paired.group("firstRelation");
			String relation = paired.group("relation");
			return ("이상".equals(relation) || "이하".equals(relation))
					&& (firstRelation == null || firstRelation.equals(relation))
					&& new BigDecimal(paired.group("otherThreshold")).compareTo(new BigDecimal("4.3")) <= 0
					&& matchesThreshold(paired, condition, expected)
					&& matchesGpaPeriod(paired, condition);
		}

		var ratios = GPA_RATIO.matcher(quote);
		var scales = GPA_SCALE.matcher(quote);
		boolean hasRatio = ratios.find();
		boolean hasScale = scales.find();
		if (hasRatio && (!hasScale || ratios.start() < scales.start())) {
			return hasConfirmedGpaRatio(condition, expected, matchingQuote);
		}
		if (!hasScale) {
			return false;
		}
		while (hasRatio) {
			if (new BigDecimal(ratios.group("scale")).compareTo(GPA_MAX) == 0) {
				return false;
			}
			hasRatio = ratios.find();
		}

		boolean confirmed = false;
		do {
			String scale = scales.group(1) == null ? scales.group(2) : scales.group(1);
			if (new BigDecimal(scale).compareTo(GPA_MAX) != 0) {
				if (declaredScale == null) {
					return false;
				}
				continue;
			}

			var before = THRESHOLD_BEFORE_SCALE.matcher(quote.substring(0, scales.start()));
			String tail = quote.substring(scales.end());
			var after = THRESHOLD_AFTER_SCALE.matcher(tail);
			confirmed |= (before.find() && SCALE_END.matcher(tail).lookingAt() && matchesThreshold(before, condition, expected))
					|| (after.lookingAt() && matchesThreshold(after, condition, expected));
		} while (scales.find());
		return confirmed;
	}

	private static boolean hasConfirmedGpaRatio(ScholarshipCondition condition, JsonNode expected, String quote) {
		var ratio = GPA_RATIO_CLAUSE.matcher(quote);
		if (!ratio.matches() || new BigDecimal(ratio.group("scale")).compareTo(GPA_MAX) != 0
				|| !matchesThreshold(ratio, condition, expected)) {
			return false;
		}
		if (!matchesGpaPeriod(ratio, condition)) {
			return false;
		}

		String otherScale = ratio.group("otherScale");
		String otherThreshold = ratio.group("otherThreshold");
		if (otherScale == null) {
			otherScale = ratio.group("otherRatioScale");
			otherThreshold = ratio.group("otherRatioThreshold");
		}
		if (otherScale == null) {
			return true;
		}
		// A separate, explicitly scaled threshold is not used to compare the student's 4.5-scale GPA.
		BigDecimal alternateScale = new BigDecimal(otherScale);
		return alternateScale.compareTo(GPA_MAX) != 0 && alternateScale.signum() > 0
				&& new BigDecimal(otherThreshold).compareTo(alternateScale) <= 0
				&& ratio.group("relation").equals(ratio.group("otherRelation"));
	}

	private static boolean matchesGpaPeriod(Matcher clause, ScholarshipCondition condition) {
		String period = clause.group("period");
		boolean previousSemester = period != null && period.startsWith("직전");
		return previousSemester == "previousSemesterGpa".equals(condition.getFieldName());
	}

	private static boolean matchesThreshold(Matcher threshold, ScholarshipCondition condition,
			JsonNode expected) {
		if (new BigDecimal(threshold.group("threshold")).compareTo(expected.decimalValue()) != 0) {
			return false;
		}
		String relation = threshold.group("relation");
		return switch (condition.getOperator()) {
			case "GTE" -> "이상".equals(relation);
			case "LTE" -> "이하".equals(relation);
			case "EQ" -> relation.endsWith("동일") || relation.endsWith("일치");
			default -> false;
		};
	}

	private static boolean isEnumName(JsonNode value, Enum<?>[] options) {
		if (!value.isString()) {
			return false;
		}
		for (Enum<?> option : options) {
			if (option.name().equals(value.asString())) {
				return true;
			}
		}
		return false;
	}

	private ConditionResult conditionResult(ScholarshipCondition condition, EvaluatedValue evaluated) {
		var actual = evaluated.actual();
		var evaluation = evaluated.result();
		String field = condition.getFieldName();
		if (VOLUNTEER_HOURS.equals(field)) {
			return volunteerConditionResult(condition, actual, evaluation);
		}
		JsonNode actualValue = actual.isNumber() || actual.isString() ? actual : null;
		String unit = evaluation.gap() == null ? null : switch (field) {
			case AGE -> "세";
			case "grade" -> "학년";
			default -> "학점";
		};
		String message = evaluated.message() == null ? conditionMessage(evaluation.reason()) : evaluated.message();
		return new ConditionResult(condition.getConditionId(), field, condition.isRequired(), actualValue,
				condition.getDescription(), evaluation.gap(), unit, evaluation.reason(), message);
	}

	private ConditionResult volunteerConditionResult(ScholarshipCondition condition, JsonNode actual,
			ConditionEvaluation evaluation) {
		BigDecimal duration = volunteerMinutes(actual);
		BigDecimal gap = evaluation.gap();
		String unit = null;
		if (duration != null || gap != null) {
			// Prefer hours only when both values have an exact decimal representation. Otherwise use minutes.
			boolean exactHours = hasExactHours(duration) && hasExactHours(gap);
			unit = exactHours ? "시간" : "분";
			if (exactHours) {
				duration = duration == null ? null : duration.divide(MINUTES_PER_HOUR);
				gap = gap == null ? null : gap.divide(MINUTES_PER_HOUR);
			}
		}
		String message = gap == null ? conditionMessage(evaluation.reason())
				: "봉사시간이 " + gap.stripTrailingZeros().toPlainString() + unit + " 부족합니다.";
		return new ConditionResult(condition.getConditionId(), condition.getFieldName(), condition.isRequired(),
				duration == null ? null : json.getNodeFactory().numberNode(duration), condition.getDescription(),
				gap, unit, evaluation.reason(), message);
	}

	private static boolean hasExactHours(BigDecimal minutes) {
		// Dividing by 60 can repeat only if the factor of 3 cannot be cancelled.
		return minutes == null || minutes.unscaledValue().mod(THREE).signum() == 0;
	}

	private static String conditionMessage(ConditionReason reason) {
		return switch (reason) {
			case CONDITION_NOT_MET -> "저장된 학생 정보가 공고의 조건을 충족하지 않습니다.";
			case PROFILE_VALUE_MISSING -> "조건을 비교할 학생 정보가 필요합니다.";
			default -> "공고 원문에서 조건을 직접 확인해 주세요.";
		};
	}

	private static ApplicationPeriodStatus periodAt(Instant at, Instant start, Instant end) {
		if (start != null && end != null && start.isAfter(end)) {
			return ApplicationPeriodStatus.UNKNOWN;
		}
		if (start != null && at.isBefore(start)) {
			return ApplicationPeriodStatus.NOT_STARTED;
		}
		if (end != null && at.isAfter(end)) {
			return ApplicationPeriodStatus.CLOSED;
		}
		return start != null && end != null ? ApplicationPeriodStatus.OPEN : ApplicationPeriodStatus.UNKNOWN;
	}

	private static String summary(EligibilityStatus status) {
		return switch (status) {
			case ELIGIBLE -> "필수 자격조건을 충족했습니다.";
			case INELIGIBLE -> "충족하지 못한 필수 자격조건이 있습니다.";
			case NEEDS_REVIEW -> "확인이 필요한 자격조건이 있습니다.";
		};
	}

	record NoticeSource(boolean gachonIssuer, boolean gachonBoard, boolean conflictingBasis, String body) {
		boolean containsStandaloneEligibilityStatement(String statement, boolean enrollment) {
			var clause = Pattern.compile("(?U)(?:\\A|[.。]\\s+)"
					+ "(?:(?:지원\\s*)?(?:자격|대상|조건)\\s*[:：]\\s*)?"
					+ Pattern.quote(statement) + "(?=\\z|[.。](?=\\s|\\z))").matcher(body);
			if (!clause.find()) {
				return false;
			}
			String followingText = body.substring(clause.end());
			return !DEPARTMENT_EXCEPTION_NOTICE.matcher(followingText).find()
					&& (!enrollment || !ENROLLMENT_EXCLUSION.matcher(followingText).find());
		}

		boolean containsCompleteDepartmentRestriction(String quote) {
			String statement = NOTICE_WHITESPACE.matcher(quote).replaceAll(" ").strip().replaceFirst("[.。]$", "");
			var restriction = Pattern.compile("(?U)(?:\\A|[.。]\\s+)" + NOTICE_HEADING + Pattern.quote(statement.stripTrailing())
					+ "(?:\\z|[.。](?=\\s|\\z))").matcher(body);
			if (!restriction.find()) {
				return false;
			}
			String followingText = body.substring(restriction.end());
			// An exception may be stated separately from the quoted restriction.
			return !DEPARTMENT_EXCEPTION_NOTICE.matcher(followingText).find()
					&& !ALTERNATIVE_DEPARTMENT_ELIGIBILITY.matcher(followingText).find();
		}

		boolean hasAlternativeAfter(String quote) {
			String normalizedQuote = NOTICE_WHITESPACE.matcher(quote).replaceAll(" ").strip();
			// A shortened source quote can end just before the alternative condition.
			return Pattern.compile(Pattern.quote(normalizedQuote) + GPA_ALTERNATIVE_SUFFIX.pattern()).matcher(body).find();
		}

		static NoticeSource from(String organization, String sourceUrl, String body) {
			String issuer = organization == null ? "" : organization.strip();
			boolean gachonIssuer = "가천대학교".equals(issuer) || "가천대".equals(issuer);
			boolean conflictingBasis = GPA_OTHER_BASIS.matcher(body).find() || GPA_SCALE.matcher(body).results()
					.map(scale -> scale.group(1) == null ? scale.group(2) : scale.group(1))
					.anyMatch(scale -> new BigDecimal(scale).compareTo(GPA_MAX) != 0);
			boolean gachonBoard = sourceUrl != null && GACHON_BOARD_POST.matcher(sourceUrl).matches();
			return new NoticeSource(gachonIssuer, gachonBoard, conflictingBasis, body);
		}
	}

	record Result(EligibilityStatus status, ApplicationPeriodStatus period, List<String> reasons,
			List<ConditionResult> unmet, List<ConditionResult> unresolved, List<EvaluatedCondition> evidence) { }

	private record EvaluatedValue(JsonNode actual, ConditionEvaluation result, String message) {
		private EvaluatedValue(JsonNode actual, ConditionEvaluation result) {
			this(actual, result, null);
		}
	}

	record EvaluatedCondition(ScholarshipCondition source, String explanation) { }

}
