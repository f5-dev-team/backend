package com.f5.scholarship_backend.domain.scholarship.service;

import java.time.Clock;
import com.f5.scholarship_backend.domain.scholarship.entity.ScholarshipNoticeClassification;
import com.f5.scholarship_backend.domain.scholarship.entity.ScholarshipNoticeClassification.Source;
import com.f5.scholarship_backend.domain.scholarship.entity.ScholarshipNoticeType;
import com.f5.scholarship_backend.domain.scholarship.entity.ScholarshipVersion;
import com.f5.scholarship_backend.domain.scholarship.repository.ScholarshipNoticeClassificationRepository;
import com.f5.scholarship_backend.domain.scholarship.repository.ScholarshipRepository;
import com.f5.scholarship_backend.domain.scholarship.repository.ScholarshipVersionRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

@Service
public class ScholarshipNoticeClassificationService {
	private final ScholarshipNoticeClassifier classifier;
	private final ScholarshipNoticeClassificationRepository classifications;
	private final ScholarshipRepository scholarships;
	private final ScholarshipVersionRepository versions;
	private final Clock clock;

	public ScholarshipNoticeClassificationService(ScholarshipNoticeClassifier classifier,
			ScholarshipNoticeClassificationRepository classifications, ScholarshipRepository scholarships,
			ScholarshipVersionRepository versions, Clock clock) {
		this.classifier = classifier;
		this.classifications = classifications;
		this.scholarships = scholarships;
		this.versions = versions;
		this.clock = clock;
	}

	@Transactional(propagation = Propagation.MANDATORY)
	public void recordNewVersion(ScholarshipVersion version) {
		var decision = classifier.classify(version.getTitle(), version.getSourceText());
		classifications.save(new ScholarshipNoticeClassification(version, decision.type(), Source.RULE,
				decision.reason(), clock.instant()));
	}

	@Transactional(isolation = Isolation.READ_COMMITTED)
	public ApplyResult applyReviewed(long scholarshipId, int version, ScholarshipNoticeType type) {
		if (scholarships.findByIdForUpdate(scholarshipId).isEmpty()) {
			return ApplyResult.SKIPPED;
		}
		var latest = versions.findFirstByScholarshipIdOrderByVersionDesc(scholarshipId).orElse(null);
		if (latest == null || latest.getVersion() != version || latest.getTitle().stripLeading().startsWith("[테스트]")) {
			return ApplyResult.SKIPPED;
		}
		var existing = classifications.findById(new ScholarshipVersion.Key(scholarshipId, version)).orElse(null);
		if (existing != null && existing.getSource() == Source.REVIEWED && existing.getNoticeType() == type) {
			return ApplyResult.UNCHANGED;
		}
		classifications.save(new ScholarshipNoticeClassification(latest, type, Source.REVIEWED,
				"OPERATOR_REVIEW", clock.instant()));
		return ApplyResult.APPLIED;
	}

	public enum ApplyResult {
		APPLIED, UNCHANGED, SKIPPED
	}
}
