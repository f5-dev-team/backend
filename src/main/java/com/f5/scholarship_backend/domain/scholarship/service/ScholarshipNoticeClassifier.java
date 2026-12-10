package com.f5.scholarship_backend.domain.scholarship.service;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;
import com.f5.scholarship_backend.domain.scholarship.entity.ScholarshipNoticeType;
import org.jsoup.Jsoup;
import org.jsoup.nodes.Element;
import org.jsoup.nodes.Node;
import org.jsoup.nodes.TextNode;
import org.jsoup.select.NodeVisitor;
import org.springframework.stereotype.Component;

import static com.f5.scholarship_backend.domain.scholarship.entity.ScholarshipNoticeType.*;

@Component
public class ScholarshipNoticeClassifier {
	private static final Pattern TITLE_PREFIX = Pattern.compile("^(?:(?:\\[(?:글로벌|메디컬|공통)\\]|RE\\s*:)[\\s]*)+",
			Pattern.CASE_INSENSITIVE);
	private static final Pattern LABEL = Pattern.compile(
			"^(?:신규\\s*|추가\\s*)?(?:신청|지원|접수)\\s*(대상|자격|기간|방법|절차|처)(?:\\s*[:：]\\s*(.*)|\\s+(.+))?$");
	private static final Pattern NUMBER = Pattern.compile("^(?:[\\d가-하]+[.)]|[•○▪※*])\\s*");
	private static final Pattern TARGET = Pattern.compile("신규|추가\\s*모집|장학|희망\\s*근로지|근로장학생");
	private static final Pattern INTAKE = Pattern.compile("(?:(?:신규|추가)\\s*(?:장학생|근로장학생)?\\s*(?:모집|신청|접수)"
			+ "|(?:장학생|국가근로|희망\\s*근로지).{0,32}(?:모집|신청을\\s*받|신청해\\s*주|신청\\s*안내))");
	private static final Pattern METHOD = Pattern.compile(
			"붙임|첨부|참조|포털|홈페이지|접수처|이메일|메일|@|https?://|시스템|제출|방문|신청서|메뉴|링크|신청\\s*[→>]|온라인");
	private static final String RESULT_SUBJECT = "(?:(?:최종\\s*)?(?:선발|선정)\\s*(?:결과|명단)|합격자\\s*명단)";
	private static final Pattern RESULT_TITLE = Pattern.compile(RESULT_SUBJECT + "|합격자\\s*발표");
	private static final Pattern RESULT_BODY = Pattern.compile(RESULT_SUBJECT
			+ ".{0,55}(?:발표|공지|공개|게시|안내|(?:아래|붙임|첨부).{0,14}(?:같|확인)|확인)");
	private static final Pattern FUTURE = Pattern.compile("추후|예정|발표\\s*일(?:정|시|자)?(?:\\s*[:：]|$)"
			+ "|(?:발표|공지|공개|게시)\\s*[:：]\\s*\\d|(?:발표|공지|공개|게시)(?:\\s*를)?\\s*(?:할|하겠|됩니다)");
	private static final Pattern CLAUSE_BOUNDARY = Pattern.compile("(?<=[.!?。！？])\\s+|[,，]\\s+");
	private static final Pattern SCHEDULE = Pattern.compile("^(?:추후\\s*일정|향후\\s*일정|(?:결과|합격자)\\s*발표\\s*일정)");
	private static final Pattern FOLLOW_UP = Pattern.compile(
			"(?:이미\\s*)?선발(?:된|되신|된\\s*)\\s*(?:학생|장학생)|합격자(?:에\\s*한해|만|\\s*(?:제출|서류|등록))"
			+ "|선발자\\s*(?:안내|대상|제출|서류|등록|유의사항)|기존\\s*(?:근로자|근로장학생).{0,25}(?:유지|계속)"
			+ "|계속\\s*근로\\s*여부|성적\\s*(?:합산|정정)|계절학기\\s*성적\\s*포함");
	private static final Pattern OPERATION = Pattern.compile(
			"수혜\\s*내역\\s*확인|근로\\s*(?:시작\\s*)?시간\\s*조정|장학금\\s*(?:지급|지급일)\\s*안내"
			+ "|장학생\\s*등록\\s*안내|근로\\s*(?:교육|오리엔테이션)\\s*안내"
			+ "|계속\\s*근로\\s*여부\\s*조사|공모전\\s*개최|선발\\s*기준\\s*안내"
			+ "|계절학기\\s*성적\\s*포함|성적\\s*(?:합산|정정)");
	private static final Pattern RESULT_ATTACHMENT = Pattern.compile("명단|붙임|첨부|합격자|선발자");
	private static final Pattern WHITESPACE = Pattern.compile("[\\s\\p{Z}]+");

	public Decision classify(String title, String sourceText) {
		String normalizedTitle = TITLE_PREFIX.matcher(normalize(title)).replaceFirst("").strip();
		List<String> blocks = blocks(sourceText);
		boolean programInTitle = TARGET.matcher(normalizedTitle).find();
		boolean resultTitle = RESULT_TITLE.matcher(normalizedTitle).find() && !FUTURE.matcher(normalizedTitle).find();
		boolean operationalTitle = OPERATION.matcher(normalizedTitle).find();
		boolean misleadingTitle = resultTitle || operationalTitle;
		String resultEvidence = "";
		String operationalEvidence = operationalTitle ? normalizedTitle : "";
		String pendingEvidence = "";
		boolean scheduled = false;
		var section = new ApplicationSection(false, false);
		for (int index = 0; index < blocks.size(); index++) {
			String block = NUMBER.matcher(blocks.get(index)).replaceFirst("");
			var label = LABEL.matcher(block);
			if (label.matches()) {
				String kind = label.group(1);
				String value = label.group(2) == null ? label.group(3) : label.group(2);
				if ((value == null || value.isBlank()) && index + 1 < blocks.size()) {
					String next = NUMBER.matcher(blocks.get(index + 1)).replaceFirst("");
					if (!LABEL.matcher(next).matches() && !isBoundary(next)) {
						value = next;
						index++;
					}
				}
				section.record(kind, value);
				continue;
			}
			String intakeClause = presentClause(block, INTAKE);
			boolean newIntake = !intakeClause.isEmpty();
			boolean followUp = FOLLOW_UP.matcher(block).find() || OPERATION.matcher(block).find();
			String resultClause = presentClause(block, RESULT_BODY);
			boolean result = !resultClause.isEmpty();
			boolean resultsHeading = !result && resultTitle && index < 3 && block.length() < 100
					&& RESULT_TITLE.matcher(block).find() && !FUTURE.matcher(block).find()
					&& !SCHEDULE.matcher(block).find() && blocks.size() > index + 1
					&& RESULT_ATTACHMENT.matcher(blocks.get(index + 1)).find();
			if (isBoundary(block)) {
				if (section.verified(programInTitle, misleadingTitle)) {
					return new Decision(RECRUITMENT, "NEW_APPLICATION", section.evidence());
				}
				if (pendingEvidence.isEmpty() && section.unresolved(misleadingTitle)) {
					pendingEvidence = section.evidence();
				}
				if (SCHEDULE.matcher(block).find()) {
					scheduled = true;
				} else if (newIntake || followUp) {
					scheduled = false;
				}
				section = new ApplicationSection(newIntake && !followUp,
						scheduled || followUp || (!newIntake && (result || resultsHeading)));
				section.intakeEvidence = intakeClause;
			}
			if (resultEvidence.isEmpty() && !scheduled && (result || resultsHeading)) {
				resultEvidence = result ? resultClause : block + " / " + blocks.get(index + 1);
			}
			if (followUp) {
				operationalEvidence = block;
			}
		}
		if (section.verified(programInTitle, misleadingTitle)) {
			return new Decision(RECRUITMENT, "NEW_APPLICATION", section.evidence());
		}
		if (pendingEvidence.isEmpty() && section.unresolved(misleadingTitle)) {
			pendingEvidence = section.evidence();
		}
		if (!pendingEvidence.isEmpty()) {
			return new Decision(REVIEW_PENDING, "UNCLEAR_SCOPE", pendingEvidence);
		}
		if (!resultEvidence.isEmpty()) {
			return new Decision(RESULT, "SELECTION_RESULT", resultEvidence);
		}
		if (!operationalEvidence.isEmpty()) {
			return new Decision(OTHER, "OPERATION_NOTICE", operationalEvidence);
		}
		return new Decision(REVIEW_PENDING, "UNCLEAR_SCOPE", blocks.stream()
				.filter(ScholarshipNoticeClassifier::isBoundary).findFirst()
				.orElse(blocks.isEmpty() ? "" : blocks.get(0)));
	}

	private static String presentClause(String block, Pattern signal) {
		if (!signal.matcher(block).find() || SCHEDULE.matcher(block).find()) {
			return "";
		}
		for (String clause : CLAUSE_BOUNDARY.split(block)) {
			if (signal.matcher(clause).find() && !FUTURE.matcher(clause).find()) {
				return clause;
			}
		}
		return "";
	}

	private static boolean isBoundary(String block) {
		return SCHEDULE.matcher(block).find() || FOLLOW_UP.matcher(block).find()
				|| OPERATION.matcher(block).find() || RESULT_TITLE.matcher(block).find() || INTAKE.matcher(block).find();
	}

	private static List<String> blocks(String sourceText) {
		if (sourceText == null || sourceText.isBlank()) {
			return List.of();
		}
		var body = Jsoup.parseBodyFragment(sourceText).body();
		var text = new StringBuilder();
		body.traverse(new NodeVisitor() {
			@Override
			public void head(Node node, int depth) {
				if (node instanceof TextNode content) {
					text.append(content.getWholeText());
				} else if (node instanceof Element element) {
					String tag = element.normalName();
					if (tag.equals("td") || tag.equals("th")) {
						text.append(' ');
					} else if (element.isBlock() || tag.equals("br")) {
						text.append('\n');
					}
				}
			}

			@Override
			public void tail(Node node, int depth) {
				if (node instanceof Element element && element.isBlock()
						&& !element.normalName().equals("td") && !element.normalName().equals("th")) {
					text.append('\n');
				}
			}
		});
		var blocks = new ArrayList<String>();
		text.toString().lines().map(ScholarshipNoticeClassifier::normalize)
				.filter(line -> !line.isEmpty()).forEach(blocks::add);
		return blocks;
	}

	private static String normalize(String text) {
		return text == null ? "" : WHITESPACE.matcher(text).replaceAll(" ").strip();
	}

	public record Decision(ScholarshipNoticeType type, String reason, String evidence) { }

	private static final class ApplicationSection {
		private final boolean explicitIntake;
		private boolean restricted;
		private boolean target;
		private boolean period;
		private boolean method;
		private String intakeEvidence = "";
		private final List<String> fieldEvidence = new ArrayList<>();

		private ApplicationSection(boolean explicitIntake, boolean restricted) {
			this.explicitIntake = explicitIntake;
			this.restricted = restricted;
		}

		private void record(String kind, String value) {
			if (value == null || value.isBlank()) {
				return;
			}
			restricted |= FOLLOW_UP.matcher(value).find();
			fieldEvidence.add(kind + ": " + value);
			switch (kind) {
				case "대상", "자격" -> target = true;
				case "기간" -> period = true;
				case "방법", "절차", "처" -> method |= kind.equals("처") || METHOD.matcher(value).find();
				default -> { }
			}
		}

		private boolean verified(boolean programInTitle, boolean misleadingTitle) {
			return !restricted && method && (target || period)
					&& (explicitIntake || programInTitle && !misleadingTitle);
		}

		private boolean unresolved(boolean misleadingTitle) {
			return !restricted && (explicitIntake || method && !misleadingTitle);
		}

		private String evidence() {
			String fields = String.join(" / ", fieldEvidence);
			return intakeEvidence.isEmpty() || fields.isEmpty()
					? intakeEvidence + fields : intakeEvidence + " / " + fields;
		}
	}
}
