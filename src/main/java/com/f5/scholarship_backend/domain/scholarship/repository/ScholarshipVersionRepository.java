package com.f5.scholarship_backend.domain.scholarship.repository;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import com.f5.scholarship_backend.domain.scholarship.entity.ScholarshipVersion;
import org.springframework.data.jpa.repository.*;
import org.springframework.data.repository.query.Param;

public interface ScholarshipVersionRepository extends JpaRepository<ScholarshipVersion, ScholarshipVersion.Key> {
	Optional<DocumentVersion> findTopByScholarshipIdOrderByVersionDesc(Long scholarshipId);

	interface DocumentVersion {
		int getVersion();
		String getOrigin();
		Long getChangedByUserId();
	}
	Optional<ScholarshipVersion> findFirstByScholarshipIdOrderByVersionDesc(Long scholarshipId);
	@Query("""
			select v from ScholarshipVersion v
			where v.version = (select max(latest.version) from ScholarshipVersion latest
			                   where latest.scholarshipId = v.scholarshipId)
			order by v.scholarshipId
			""")
	List<ScholarshipVersion> findLatestForNoticeClassification();

	@Query("""
			select v.scholarshipId from ScholarshipVersion v
			where v.applicationEndAt > :now and v.applicationEndAt <= :cutoff
			    and (v.applicationStartAt is null or v.applicationStartAt <= :now)
			    and v.version = (select max(latest.version) from ScholarshipVersion latest
			                     where latest.scholarshipId = v.scholarshipId)
			order by v.scholarshipId
			""")
	List<Long> findDeadlineNotificationCandidates(Instant now, Instant cutoff);

	@Query("""
			select v.sourceAttachments from ScholarshipVersion v
			where v.scholarshipId = :scholarshipId and v.version < :version
			""")
	List<String> findPriorSourceAttachments(long scholarshipId, int version);

	@Query("select count(v) from ScholarshipVersion v where v.scholarshipId=:id and v.version>:baseline and (v.changedByUserId is not null or v.origin not in ('CRAWLER','AI'))")
	long countProtectedSince(@Param("id") Long id, @Param("baseline") int baseline);
}
