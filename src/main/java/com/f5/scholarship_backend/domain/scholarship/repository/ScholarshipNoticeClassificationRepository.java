package com.f5.scholarship_backend.domain.scholarship.repository;

import com.f5.scholarship_backend.domain.scholarship.entity.ScholarshipNoticeClassification;
import com.f5.scholarship_backend.domain.scholarship.entity.ScholarshipVersion;
import org.springframework.data.jpa.repository.JpaRepository;

public interface ScholarshipNoticeClassificationRepository
		extends JpaRepository<ScholarshipNoticeClassification, ScholarshipVersion.Key> { }
