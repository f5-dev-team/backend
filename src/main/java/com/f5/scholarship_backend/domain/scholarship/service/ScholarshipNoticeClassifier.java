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
			"^(?:신규\\s*|추가\\s*)?(?:(?:신청|지원|접수|제출|추천|선발(?=\\s*(?:대상|자격))|모집(?:\\s*\\(연장\\))?)\\s*"
			+ "(?<kind>기한\\s*및\\s*(?:방법|제출)|대상|자격|기간|기한|마감일|방법|절차|장소|처)|(?<window>지원\\s*접수)"
			+ "|(?<channel>(?:\\d+\\s*차\\s*)?(?:온라인|방문|우편)\\s*접수|WIND\\s*신청|접수(?=\\s*[:：])))"
			+ "(?:\\s*[:：-]\\s*(?<delimitedValue>.*)|\\s+(?<plainValue>.+))?$");
	private static final Pattern NUMBER = Pattern.compile("^(?:[\\d가-하]+[.)]|[o◦](?=\\s)|[-•○▪※*□■▣])\\s*");
	private static final Pattern TARGET = Pattern.compile("신규|추가\\s*모집|장학|희망\\s*근로지|근로장학생");
	private static final Pattern PROGRAM_FIELD = Pattern.compile("^장\\s*학\\s*명\\s*[:：]\\s*\\S");
	private static final Pattern INTAKE = Pattern.compile("(?:(?:신규|추가)\\s*(?:장학생|근로장학생)?\\s*(?:모집|신청|접수)"
			+ "|(?:장학생|국가근로|희망\\s*근로지).{0,32}(?:모집|신청을\\s*받|신청해\\s*주|신청\\s*안내))");
	private static final Pattern METHOD = Pattern.compile(
			"붙임|첨부|참조|포털|홈페이지|접수처|이메일|메일|@|https?://|시스템|제출|방문|신청서|메뉴|링크|신청\\s*[→>]"
			+ "|온라인|개별\\s*신청|기관.{0,25}통한\\s*신청");
	private static final String RESULT_SUBJECT = "(?:(?:최종\\s*)?(?:선발|선정)\\s*(?:\\(\\s*\\d+\\s*차\\s*\\)\\s*)?(?:결과|명단)|합격자\\s*명단)";
	private static final Pattern RESULT_TITLE = Pattern.compile(RESULT_SUBJECT + "|합격자\\s*발표");
	private static final Pattern RESULT_BODY = Pattern.compile(RESULT_SUBJECT
			+ ".{0,55}(?:발표|공지|공개|게시|안내|(?:아래|붙임|첨부).{0,14}(?:같|확인|참조)|확인)");
	private static final Pattern FUTURE = Pattern.compile("추후|예정|발표\\s*일(?:정|시|자)?(?:\\s*[:：]|$)"
			+ "|(?:발표|공지|공개|게시)\\s*[:：]\\s*\\d|(?:발표|공지|공개|게시)(?:\\s*를)?\\s*(?:할|하겠|됩니다)");
	private static final Pattern CLAUSE_BOUNDARY = Pattern.compile("(?<=[.!?。！？])\\s+|[,，]\\s+");
	private static final Pattern REFERENCE = Pattern.compile(
			"(?:안내|공고)[\"'’”」』]?\\s*(?:글\\s*)?(?:참고|참조)|(?:세부사항|자세한\\s*내용).{0,100}[\"'’”」』]\\s*(?:참고|참조)");
	private static final Pattern RESULT_NOTICE_REFERENCE = Pattern.compile(RESULT_SUBJECT
			+ "(?:\\s*(?:및|와|과)\\s*[^()\\[\\]\"'’”]{1,30}?)?\\s*"
			+ "(?:(?:안내|공고)[\"'’”」』]?\\s*(?:글\\s*)?|(?:는|은)?\\s*(?:기존|이전|별도)\\s*(?:안내|공고)(?:를|을)?\\s*)"
			+ "(?:참고|참조|확인)");
	private static final Pattern DATED_WINDOW = Pattern.compile(
			"\\d{1,2}\\s*월\\s*\\d{1,2}\\s*일|\\d{1,2}\\s*[./-]\\s*\\d{1,2}(?!\\d)");
	private static final Pattern SCHEDULE = Pattern.compile("^(?:추후\\s*일정|향후\\s*일정|(?:결과|합격자)\\s*발표\\s*일정)");
	private static final Pattern FOLLOW_UP = Pattern.compile(
			"(?:이미\\s*)?선발(?:된|되신|된\\s*)\\s*(?:학생|장학생)|합격자(?:에\\s*한해|만|\\s*(?:제출|서류|등록))"
			+ "|선발자\\s*(?:안내|대상|제출|서류|등록|유의사항)|기존\\s*(?:근로자|근로장학생).{0,25}(?:유지|계속)"
			+ "|계속\\s*근로\\s*여부|성적\\s*(?:합산|정정)|계절학기\\s*성적\\s*포함");
	private static final Pattern OPERATION = Pattern.compile(
			"수혜\\s*내역\\s*확인|근로\\s*(?:시작\\s*)?시간\\s*조정|장학금\\s*(?:지급|지급일)\\s*안내"
			+ "|장학생.{0,35}등록\\s*안내|장학금\\s*안내\\s*서비스|학기초과생.{0,35}학자금대출.{0,35}안내"
			+ "|신입생\\s*[,·]\\s*편입생\\s*장학금\\s*신청\\s*안내|근로\\s*(?:교육|오리엔테이션)\\s*안내"
			+ "|계속\\s*근로['’”]?\\s*여부\\s*조사|공모전\\s*개최|선발\\s*기준\\s*안내"
			+ "|계절학기\\s*성적\\s*포함|성적\\s*(?:합산|정정)");
	private static final Pattern RESULT_ATTACHMENT = Pattern.compile("명단|붙임|첨부|합격자|선발자");
	private static final Pattern WHITESPACE = Pattern.compile("[\\s\\p{Z}]+");

	public Decision classify(String title, String sourceText) {
		String normalizedTitle = TITLE_PREFIX.matcher(normalize(title)).replaceFirst("").strip();
		List<String> blocks = blocks(sourceText);
		boolean programIdentified = TARGET.matcher(normalizedTitle).find() || blocks.stream()
				.map(block -> NUMBER.matcher(block).replaceFirst(""))
				.anyMatch(block -> PROGRAM_FIELD.matcher(block).find());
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
				String channel = label.group("channel");
				String kind = label.group("window") == null ? label.group("kind") : "기간";
				String value = label.group("delimitedValue") == null ? label.group("plainValue") : label.group("delimitedValue");
				if ((value == null || value.isBlank()) && index + 1 < blocks.size()) {
					String next = NUMBER.matcher(blocks.get(index + 1)).replaceFirst("");
					if (!LABEL.matcher(next).matches() && !isBoundary(next)) {
						value = next;
						index++;
					}
				}
				if (channel != null) {
					section.recordChannel(channel, value);
				} else {
					section.record(kind, value);
				}
				continue;
			}
			String intakeClause = presentClause(block, INTAKE, REFERENCE);
			boolean newIntake = !intakeClause.isEmpty();
			boolean followUp = FOLLOW_UP.matcher(block).find() || OPERATION.matcher(block).find();
			String resultClause = presentClause(block, RESULT_BODY, RESULT_NOTICE_REFERENCE);
			boolean result = !resultClause.isEmpty();
			boolean resultsHeading = !result && resultTitle && index < 3 && block.length() < 100
					&& RESULT_TITLE.matcher(block).find() && !FUTURE.matcher(block).find()
					&& !RESULT_NOTICE_REFERENCE.matcher(block).find()
					&& !SCHEDULE.matcher(block).find() && blocks.size() > index + 1
					&& RESULT_ATTACHMENT.matcher(blocks.get(index + 1)).find();
			if (isBoundary(block)) {
				if (section.verified(programIdentified, misleadingTitle)) {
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
		if (section.verified(programIdentified, misleadingTitle)) {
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

	private static String presentClause(String block, Pattern signal, Pattern reference) {
		if (!signal.matcher(block).find() || SCHEDULE.matcher(block).find()) {
			return "";
		}
		for (String clause : CLAUSE_BOUNDARY.split(block)) {
			if (signal.matcher(clause).find() && !FUTURE.matcher(clause).find()
					&& !reference.matcher(clause).find()) {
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
				case "기간", "기한", "마감일" -> period |= DATED_WINDOW.matcher(value).find();
				case "장소", "처" -> method = true;
				case "방법", "절차" -> {
					boolean actionable = METHOD.matcher(value).find();
					method |= actionable;
					period |= actionable && DATED_WINDOW.matcher(value).find();
				}
				default -> {
					// Some notices give the deadline and submission method under a single heading.
					period |= DATED_WINDOW.matcher(value).find();
					method |= METHOD.matcher(value).find();
				}
			}
		}

		private void recordChannel(String channel, String value) {
			if (value != null && !value.isBlank()) {
				restricted |= FOLLOW_UP.matcher(value).find();
				fieldEvidence.add(channel + ": " + value);
				method = true;
				period |= DATED_WINDOW.matcher(value).find();
			}
		}

		private boolean verified(boolean programIdentified, boolean misleadingTitle) {
			return !restricted && method && (target || period)
					&& (explicitIntake || programIdentified && !misleadingTitle);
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
