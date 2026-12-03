package com.f5.scholarship_backend.domain.notification.service;

import java.time.Clock;
import java.time.Duration;
import java.time.temporal.ChronoUnit;
import com.f5.scholarship_backend.domain.scholarship.repository.ScholarshipVersionRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

@Component
@ConditionalOnProperty(name = "notification.deadline.enabled", havingValue = "true")
public class DeadlineNotificationJob {
	private static final Logger log = LoggerFactory.getLogger(DeadlineNotificationJob.class);
	private final ScholarshipVersionRepository versions;
	private final NotificationGenerationService generation;
	private final Clock clock;
	private final Duration window;

	public DeadlineNotificationJob(ScholarshipVersionRepository versions, NotificationGenerationService generation,
			Clock clock, @Value("${notification.deadline.window-hours:72}") long windowHours) {
		if (windowHours < 1) {
			throw new IllegalArgumentException("마감 임박 알림 기준 시각은 1시간 이상이어야 합니다.");
		}
		this.versions = versions;
		this.generation = generation;
		this.clock = clock;
		this.window = Duration.ofHours(windowHours);
	}

	@Scheduled(fixedDelayString = "${notification.deadline.poll-delay:PT15M}")
	public void run() {
		var now = clock.instant().truncatedTo(ChronoUnit.MICROS);
		var cutoff = now.plus(window);
		for (long id : versions.findDeadlineNotificationCandidates(now, cutoff)) {
			try {
				generation.recordDeadline(id, now, cutoff);
			} catch (RuntimeException failure) {
				log.warn("마감 임박 알림 저장 실패 scholarshipId={}, error={}", id, failure.getClass().getSimpleName());
			}
		}
	}
}
