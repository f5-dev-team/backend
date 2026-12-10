package com.f5.scholarship_backend.domain.scholarship.service;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.List;
import com.f5.scholarship_backend.ScholarshipBackendApplication;
import com.f5.scholarship_backend.domain.scholarship.entity.Scholarship;
import com.f5.scholarship_backend.domain.scholarship.entity.ScholarshipVersion;
import com.f5.scholarship_backend.domain.scholarship.repository.ScholarshipNoticeClassificationRepository;
import com.f5.scholarship_backend.domain.scholarship.repository.ScholarshipRepository;
import com.f5.scholarship_backend.domain.scholarship.repository.ScholarshipVersionRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.boot.DefaultApplicationArguments;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.scheduling.config.TaskManagementConfigUtils;

import static org.assertj.core.api.Assertions.assertThat;

class ScholarshipNoticeBackfillCommandTest {
	@TempDir Path directory;

	@Test
	void runsOutsideTheWebServerAndReportsOnlyTheLatestVersionBeforeApplyingReviewedRows() throws Exception {
		Path emptyReport = directory.resolve("startup.csv");
		try (var context = new SpringApplicationBuilder(ScholarshipBackendApplication.class)
				.run("--spring.profiles.active=test,notice-classification-backfill",
						"--spring.jpa.hibernate.ddl-auto=create-drop",
						"--spring.datasource.url=jdbc:h2:mem:noticeBackfillCommand",
						"--notice-classification-output=" + emptyReport)) {
			assertThat(context.containsBean(TaskManagementConfigUtils.SCHEDULED_ANNOTATION_PROCESSOR_BEAN_NAME)).isFalse();
			assertThat(Files.readAllLines(emptyReport)).hasSize(1);

			var scholarships = context.getBean(ScholarshipRepository.class);
			var versions = context.getBean(ScholarshipVersionRepository.class);
			var classifications = context.getBean(ScholarshipNoticeClassificationRepository.class);
			var runner = context.getBean(ScholarshipNoticeBackfill.class);
			var now = Instant.parse("2026-12-11T00:00:00Z");
			long id = scholarships.save(new Scholarship("notice-backfill-real", now)).getId();
			long testId = scholarships.save(new Scholarship("notice-backfill-fixture", now)).getId();
			versions.saveAll(List.of(
					new ScholarshipVersion(id, 1, "이전 공고", "https://example.test/notice", null, null, now),
					new ScholarshipVersion(id, 2, "장학생 선발 결과, \"최종\"", "https://example.test/notice",
							"<p>장학생 선발 결과를 안내합니다.</p>", null, now),
					new ScholarshipVersion(testId, 1, "[테스트] 장학생 선발 결과", "https://example.test/fixture",
							"<p>장학생 선발 결과를 안내합니다.</p>", null, now)));

			Path reviewReport = directory.resolve("candidates.csv");
			runner.run(new DefaultApplicationArguments("--notice-classification-output=" + reviewReport));
			assertThat(Files.readAllLines(reviewReport)).hasSize(2).last()
					.isEqualTo(id + ",2,,RESULT,SELECTION_RESULT,\"장학생 선발 결과, \"\"최종\"\"\","
							+ "\"https://example.test/notice\",\"장학생 선발 결과를 안내합니다.\"");
			assertThat(classifications.count()).isZero();

			Path reviewed = directory.resolve("reviewed.csv");
			Files.write(reviewed, List.of("scholarshipId,version,noticeType", id + ",2,RESULT", testId + ",1,RESULT"));
			runner.run(new DefaultApplicationArguments("--notice-classification-input=" + reviewed));
			assertThat(classifications.findById(new ScholarshipVersion.Key(id, 2)).orElseThrow().getSource().name())
					.isEqualTo("REVIEWED");
			assertThat(classifications.count()).isEqualTo(1);
		}
	}
}
