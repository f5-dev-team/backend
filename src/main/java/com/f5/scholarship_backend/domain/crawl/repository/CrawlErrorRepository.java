package com.f5.scholarship_backend.domain.crawl.repository;
import java.util.List;
import com.f5.scholarship_backend.domain.crawl.entity.CrawlError;
import org.springframework.data.jpa.repository.JpaRepository;
public interface CrawlErrorRepository extends JpaRepository<CrawlError, Long> {
	List<CrawlError> findTop100ByRunIdOrderByOccurredAtAscIdAsc(long runId);
	long countByRunId(long runId);
}