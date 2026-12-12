package com.f5.scholarship_backend.domain.analysis.service;

import java.time.Clock;
import java.time.Instant;
import java.time.Duration;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Predicate;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import com.f5.scholarship_backend.domain.analysis.dto.ConditionResult;
import com.f5.scholarship_backend.domain.analysis.entity.AnalysisEvidence;
import com.f5.scholarship_backend.domain.analysis.enums.AnalysisStatus;
import com.f5.scholarship_backend.domain.analysis.enums.ApplicationPeriodStatus;
import com.f5.scholarship_backend.domain.analysis.enums.EvidenceStatus;
import com.f5.scholarship_backend.domain.analysis.repository.AnalysisEvidenceRepository;
import com.f5.scholarship_backend.domain.analysis.repository.AnalysisItemRepository;
import com.f5.scholarship_backend.domain.analysis.repository.AnalysisItemRepository.AnalysisTarget;
import com.f5.scholarship_backend.domain.analysis.repository.AnalysisJobRepository;
import com.f5.scholarship_backend.domain.matching.enums.EligibilityStatus;
import com.f5.scholarship_backend.domain.notification.service.NotificationGenerationService;
import com.f5.scholarship_backend.domain.scholarship.entity.ScholarshipCondition;
import com.f5.scholarship_backend.domain.scholarship.enums.UserScholarshipState;
import com.f5.scholarship_backend.domain.scholarship.repository.ScholarshipConditionRepository;
import org.jsoup.Jsoup;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

@Service
class AnalysisExecution {
	private static final int EXECUTION_TIMEOUT_SECONDS = 60;
	private static final Duration ABANDONED_AFTER = Duration.ofMinutes(5);
	private static final String FAILURE_CODE = "ANALYSIS_PROCESSING_FAILED";
	private static final Pattern WHITESPACE = Pattern.compile("[\\p{Z}\\s]+");

	private final AnalysisJobRepository jobs;
	private final AnalysisItemRepository items;
	private final AnalysisEvidenceRepository evidence;
	private final ScholarshipConditionRepository conditions;
	private final AnalysisResultEvaluator evaluator;
	private final JsonMapper json;
	private final Clock clock;
	private final ConditionRag rag;
	private final NotificationGenerationService notifications;

	AnalysisExecution(AnalysisJobRepository jobs, AnalysisItemRepository items,
			AnalysisEvidenceRepository evidence, ScholarshipConditionRepository conditions, AnalysisResultEvaluator evaluator,
			JsonMapper json, Clock clock, NotificationGenerationService notifications, ConditionRag rag) {
		this.jobs = jobs;
		this.items = items;
		this.evidence = evidence;
		this.conditions = conditions;
		this.evaluator = evaluator;
		this.json = json;
		this.clock = clock;
		this.rag = rag;
		this.notifications = notifications;
	}

	/** Commit the claim so status polling can see RUNNING before result processing starts. */
	@Transactional(isolation = Isolation.READ_COMMITTED)
	public Optional<Long> claimNext() {
		return jobs.findFirstByStatusOrderByCreatedAtAscIdAsc(AnalysisStatus.QUEUED)
				.filter(job -> jobs.claimQueued(job.getId(), laterOf(now(), job.getCreatedAt())) == 1)
				.map(AnalysisJobRepository.QueuedJob::getId);
	}

	/** Hold the job lock while writing results and publish COMPLETED in the same commit. */
	@Transactional(timeout = EXECUTION_TIMEOUT_SECONDS)
	public void execute(long id) {
		long ragDeadline = System.nanoTime() + Duration.ofSeconds(30).toNanos();
		var job = jobs.findForExecution(id).orElseThrow();
		if (job.getStatus() != AnalysisStatus.RUNNING) {
			return;
		}
		var profile = json.readTree(job.getProfileSnapshot());
		if (!profile.isObject()) {
			throw new IllegalStateException("Invalid analysis profile snapshot");
		}
		var targets = items.findTargets(id);
		var byScholarship = conditions.findForAnalysis(id).stream()
				.collect(Collectors.groupingBy(ScholarshipCondition::getScholarshipId));
		var evaluated = new ArrayList<EvaluatedTarget>(targets.size());
		for (var target : targets) {
			if (target.getVersion() == null) {
				throw new IllegalStateException("Analysis target version is missing");
			}
			var item = target.getItem();
			var requirements = byScholarship.getOrDefault(item.getId().scholarshipId(), List.of());
			boolean requirementsComplete = !Boolean.FALSE.equals(target.getRequirementsComplete());
			String sourceText = target.getSourceText();
			String body = sourceText == null || requirements.isEmpty() ? "" : normalize(Jsoup.parse(sourceText).text());
			Predicate<ScholarshipCondition> verifiedBodyQuote = condition -> isVerifiedBodyQuote(condition, body);
			var result = evaluator.evaluate(profile, requirements, requirementsComplete,
					job.getCreatedAt(), target.getStartAt(), target.getEndAt(),
					AnalysisResultEvaluator.NoticeSource.from(target.getOrganization(), target.getSourceUrl(), body),
					verifiedBodyQuote, target.getTitle());
			evaluated.add(new EvaluatedTarget(target, requirements, body, result));
		}

		var enriched = enrichByRecommendation(id, job.getUserId(), profile, evaluated, ragDeadline);
		for (var evaluation : evaluated) {
			var target = evaluation.target();
			var item = target.getItem();
			var requirements = evaluation.requirements();
			var result = evaluation.result();
			var unresolved = enriched.getOrDefault(evaluation.scholarshipId(), result.unresolved());
			var sources = evidenceFor(target, result.evidence(), condition -> isVerifiedBodyQuote(condition, evaluation.body()));
			EvidenceStatus evidenceStatus = EvidenceStatus.UNAVAILABLE;
			if (!sources.isEmpty()) {
				evidence.saveAll(sources);
				// A document ID identifies the attachment, but its extracted text is not available here.
				boolean allQuotesVerified = sources.size() == requirements.size()
						&& sources.stream().allMatch(source -> source.getDocumentId() == null);
				evidenceStatus = !Boolean.FALSE.equals(target.getRequirementsComplete()) && allQuotesVerified
						? EvidenceStatus.AVAILABLE : EvidenceStatus.PARTIAL;
			}
			String periodMessage = result.period() == ApplicationPeriodStatus.UNKNOWN ? "공고에서 신청 기간을 확인해 주세요." : null;
			item.complete(result.status(), result.period(), periodMessage, json.writeValueAsString(result.reasons()),
					json.writeValueAsString(result.unmet()), json.writeValueAsString(unresolved),
					evidenceStatus, laterOf(now(), job.getStartedAt()));
		}
		job.complete(now());
		jobs.flush();
		notifications.recordEligible(id, job.getCompletedAt());
	}

	private Map<Long, List<ConditionResult>> enrichByRecommendation(long analysisId, long userId, JsonNode profile,
			List<EvaluatedTarget> evaluated, long deadline) {
		if (!rag.isEnabled() || deadline - System.nanoTime() <= 0) {
			return Map.of();
		}
		var candidates = evaluated.stream()
				.filter(value -> ConditionRag.hasUnresolvedText(value.requirements(), value.result().unresolved()))
				.toList();
		if (candidates.isEmpty()) {
			return Map.of();
		}
		var metadata = items.findRecommendationMetadata(analysisId, userId, UserScholarshipState.HIDDEN).stream()
				.collect(Collectors.toMap(AnalysisItemRepository.RecommendationMetadata::getScholarshipId, value -> value));
		var ranks = new HashMap<Long, RecommendationRank>();
		for (var candidate : candidates) {
			var result = candidate.result();
			var recommendation = metadata.get(candidate.scholarshipId());
			if (recommendation != null && result.status() != EligibilityStatus.INELIGIBLE) {
				var requiredIds = candidate.requirements().stream().filter(ScholarshipCondition::isRequired)
						.map(ScholarshipCondition::getConditionId).collect(Collectors.toSet());
				ranks.put(candidate.scholarshipId(), RecommendationRank.from(result.status(),
						recommendation.getApplicationEndAt(), candidate.scholarshipId(), requiredIds,
						Stream.concat(result.unmet().stream(), result.unresolved().stream())));
			}
		}
		// Candidates outside the recommendation list keep their previous relative order after ranked candidates.
		var ordered = candidates.stream().sorted(Comparator.comparing(
				value -> ranks.get(value.scholarshipId()), Comparator.nullsLast(RecommendationRank.ORDER))).toList();
		var enriched = new HashMap<Long, List<ConditionResult>>();
		for (var candidate : ordered) {
			if (deadline - System.nanoTime() <= 0) {
				break;
			}
			enriched.put(candidate.scholarshipId(), rag.enrich(candidate.scholarshipId(), candidate.target().getVersion(),
					profile, candidate.requirements(), candidate.result().unresolved(), candidate.body(), deadline));
		}
		return enriched;
	}

	private record EvaluatedTarget(AnalysisTarget target, List<ScholarshipCondition> requirements,
			String body, AnalysisResultEvaluator.Result result) {
		long scholarshipId() {
			return target.getItem().getId().scholarshipId();
		}
	}

	private static List<AnalysisEvidence> evidenceFor(AnalysisTarget target,
			List<AnalysisResultEvaluator.EvaluatedCondition> evaluated, Predicate<ScholarshipCondition> verifiedBodyQuote) {
		if (evaluated.isEmpty()) {
			return List.of();
		}
		var id = target.getItem().getId();
		return evaluated.stream()
				.filter(entry -> entry.source().getSourceDocumentId() == null
						? verifiedBodyQuote.test(entry.source()) : !normalize(entry.source().getSourceQuote()).isEmpty())
				.map(entry -> {
					var source = entry.source();
					Long documentId = source.getSourceDocumentId();
					String explanation = documentId == null ? entry.explanation()
							: entry.explanation() + " 첨부파일의 인용 문장은 원문에서 직접 확인해 주세요.";
					return new AnalysisEvidence(id.analysisId(), id.scholarshipId(), target.getVersion(), source.getConditionId(),
							documentId, source.getSourceQuote(), explanation,
							documentId == null ? null : source.getSourcePage(), source.getSourceSection(), target.getSourceUrl());
				})
				.toList();
	}

	private static boolean isVerifiedBodyQuote(ScholarshipCondition condition, String body) {
		if (condition.getSourceDocumentId() != null || condition.getSourceQuote() == null) {
			return false;
		}
		String quote = normalize(condition.getSourceQuote());
		return !quote.isEmpty() && body.contains(quote);
	}

	private static String normalize(String text) {
		return WHITESPACE.matcher(text).replaceAll(" ").strip();
	}

	@Transactional
	public void markFailed(long id) {
		jobs.failRunning(id, now(), FAILURE_CODE, "분석을 완료하지 못했습니다. 새 분석을 요청해 주세요.");
	}

	@Transactional(isolation = Isolation.READ_COMMITTED)
	public void failAbandoned() {
		Instant now = now();
		jobs.failAbandoned(now.minus(ABANDONED_AFTER), now, FAILURE_CODE,
				"중단된 분석을 완료하지 못했습니다. 새 분석을 요청해 주세요.");
	}

	private Instant now() {
		return clock.instant().truncatedTo(ChronoUnit.MICROS);
	}

	private static Instant laterOf(Instant left, Instant right) {
		return left.isBefore(right) ? right : left;
	}
}
