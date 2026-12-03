package com.f5.scholarship_backend.domain.notification.service;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import com.f5.scholarship_backend.domain.notification.enums.NotificationType;
import com.f5.scholarship_backend.domain.notification.repository.NotificationWriter;
import com.f5.scholarship_backend.domain.scholarship.repository.ScholarshipRepository;
import com.f5.scholarship_backend.domain.scholarship.repository.ScholarshipVersionRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

@Service
public class NotificationGenerationService {
	private final NotificationWriter writer;
	private final ScholarshipRepository scholarships;
	private final ScholarshipVersionRepository versions;
	private final Clock clock;

	public NotificationGenerationService(NotificationWriter writer, ScholarshipRepository scholarships,
			ScholarshipVersionRepository versions, Clock clock) {
		this.writer = writer;
		this.scholarships = scholarships;
		this.versions = versions;
		this.clock = clock;
	}

	/** The collector holds the scholarship lock and commits the notification with the new notice. */
	@Transactional(propagation = Propagation.MANDATORY)
	public void recordNewScholarship(long scholarshipId, String title, Instant now) {
		writer.insertForSubscribers(scholarshipId, NotificationType.NEW_SCHOLARSHIP,
				"new:" + scholarshipId, "신규 장학 공고가 등록됐습니다. " + title, now);
	}

	/** AnalysisExecution holds the same job lock until both results and notifications commit. */
	@Transactional(propagation = Propagation.MANDATORY)
	public void recordEligible(long analysisId, Instant completedAt) {
		writer.insertForCompletedAnalysis(analysisId, completedAt);
	}

	@Transactional(isolation = Isolation.READ_COMMITTED)
	public void recordDeadline(long scholarshipId, Duration window) {
		// Recheck the latest version under the same lock used for collection and administrator edits.
		if (scholarships.findByIdForUpdate(scholarshipId).isEmpty()) {
			return;
		}
		var latest = versions.findFirstByScholarshipIdOrderByVersionDesc(scholarshipId).orElse(null);
		if (latest == null || latest.getApplicationEndAt() == null) {
			return;
		}
		var now = clock.instant().truncatedTo(ChronoUnit.MICROS);
		var cutoff = now.plus(window);
		var deadline = latest.getApplicationEndAt();
		var start = latest.getApplicationStartAt();
		if (!deadline.isAfter(now) || deadline.isAfter(cutoff) || (start != null && start.isAfter(now))) {
			return;
		}
		writer.insertForSubscribers(scholarshipId, NotificationType.DEADLINE_APPROACHING,
				"deadline:" + scholarshipId + ":" + deadline, "신청 마감이 얼마 남지 않았습니다. " + latest.getTitle(), now);
	}
}
