package com.f5.scholarship_backend.domain.scholarship.service;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import com.f5.scholarship_backend.domain.scholarship.entity.ScholarshipNoticeType;
import com.f5.scholarship_backend.domain.scholarship.entity.ScholarshipVersion;
import com.f5.scholarship_backend.domain.scholarship.repository.ScholarshipNoticeClassificationRepository;
import com.f5.scholarship_backend.domain.scholarship.repository.ScholarshipVersionRepository;
import com.f5.scholarship_backend.domain.scholarship.service.ScholarshipNoticeClassificationService.ApplyResult;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.context.annotation.Profile;
import org.springframework.core.env.Environment;
import org.springframework.stereotype.Component;

@Component
@Profile("notice-classification-backfill")
public class ScholarshipNoticeBackfill implements ApplicationRunner {
	private static final Logger log = LoggerFactory.getLogger(ScholarshipNoticeBackfill.class);
	private static final String REVIEW_HEADER = "scholarshipId,version,noticeType";

	private final ScholarshipVersionRepository versions;
	private final ScholarshipNoticeClassificationRepository classifications;
	private final ScholarshipNoticeClassifier classifier;
	private final ScholarshipNoticeClassificationService service;
	private final Environment environment;

	public ScholarshipNoticeBackfill(ScholarshipVersionRepository versions,
			ScholarshipNoticeClassificationRepository classifications, ScholarshipNoticeClassifier classifier,
			ScholarshipNoticeClassificationService service, Environment environment) {
		this.versions = versions;
		this.classifications = classifications;
		this.classifier = classifier;
		this.service = service;
		this.environment = environment;
	}

	@Override
	public void run(ApplicationArguments args) throws IOException {
		if (!"none".equalsIgnoreCase(environment.getProperty("spring.main.web-application-type"))) {
			throw new IllegalArgumentException("Backfill requires --spring.main.web-application-type=none");
		}
		Path output = option(args, "notice-classification-output");
		Path input = option(args, "notice-classification-input");
		if ((output == null) == (input == null)) {
			throw new IllegalArgumentException("Specify exactly one of --notice-classification-output or --notice-classification-input");
		}
		if (output != null) {
			writeReport(output);
		} else {
			apply(input);
		}
	}

	private void writeReport(Path output) throws IOException {
		var counts = new EnumMap<ScholarshipNoticeType, Integer>(ScholarshipNoticeType.class);
		try (var writer = Files.newBufferedWriter(output, StandardOpenOption.CREATE_NEW, StandardOpenOption.WRITE)) {
			writer.write("scholarshipId,version,currentNoticeType,proposedNoticeType,classificationReason,title,sourceUrl,evidenceText");
			writer.newLine();
			for (var version : versions.findLatestForNoticeClassification()) {
				if (version.getTitle().stripLeading().startsWith("[테스트]")) {
					continue;
				}
				var decision = classifier.classify(version.getTitle(), version.getSourceText());
				String currentType = classifications.findById(
						new ScholarshipVersion.Key(version.getScholarshipId(), version.getVersion()))
						.map(value -> value.getNoticeType().name()).orElse("");
				writer.write("%d,%d,%s,%s,%s,%s,%s,%s".formatted(version.getScholarshipId(), version.getVersion(),
						currentType, decision.type(), decision.reason(), csvCell(version.getTitle()),
						csvCell(version.getSourceUrl()), csvCell(decision.evidence())));
				writer.newLine();
				counts.merge(decision.type(), 1, Integer::sum);
			}
		}
		log.info("Notice classification candidates: {}", counts);
	}

	private static String csvCell(String value) {
		String cell = value == null ? "" : value;
		String trimmed = cell.stripLeading();
		if (!trimmed.isEmpty() && "=+-@".indexOf(trimmed.charAt(0)) >= 0) {
			// Prevent notice text from being interpreted as a spreadsheet formula.
			cell = "'" + cell;
		}
		return "\"" + cell.replace("\"", "\"\"") + "\"";
	}

	private void apply(Path input) throws IOException {
		var decisions = readDecisions(Files.readAllLines(input));
		var results = new EnumMap<ApplyResult, Integer>(ApplyResult.class);
		var appliedTypes = new EnumMap<ScholarshipNoticeType, Integer>(ScholarshipNoticeType.class);
		for (var decision : decisions) {
			var result = service.applyReviewed(decision.scholarshipId(), decision.version(), decision.type());
			results.merge(result, 1, Integer::sum);
			if (result == ApplyResult.APPLIED) {
				appliedTypes.merge(decision.type(), 1, Integer::sum);
			}
			if (result == ApplyResult.SKIPPED) {
				log.info("Notice classification skipped scholarshipId={} version={}", decision.scholarshipId(), decision.version());
			}
		}
		log.info("Notice classification applied={} unchanged={} skipped={} byType={}",
				results.getOrDefault(ApplyResult.APPLIED, 0), results.getOrDefault(ApplyResult.UNCHANGED, 0),
				results.getOrDefault(ApplyResult.SKIPPED, 0), appliedTypes);
	}

	static List<ReviewedDecision> readDecisions(List<String> lines) {
		if (lines.isEmpty() || !REVIEW_HEADER.equals(lines.get(0).replaceFirst("^\\uFEFF", "").strip())) {
			throw new IllegalArgumentException("Reviewed CSV header must be " + REVIEW_HEADER);
		}
		var decisions = new ArrayList<ReviewedDecision>();
		Set<Long> seen = new HashSet<>();
		for (int index = 1; index < lines.size(); index++) {
			String line = lines.get(index);
			if (line.isBlank()) {
				continue;
			}
			try {
				String[] fields = line.split(",", -1);
				if (fields.length != 3) {
					throw new IllegalArgumentException("Expected 3 fields");
				}
				long scholarshipId = Long.parseLong(fields[0].strip());
				int version = Integer.parseInt(fields[1].strip());
				var type = ScholarshipNoticeType.valueOf(fields[2].strip());
				if (scholarshipId <= 0 || version <= 0 || !seen.add(scholarshipId)) {
					throw new IllegalArgumentException("Nonpositive identifier or duplicate scholarship");
				}
				decisions.add(new ReviewedDecision(scholarshipId, version, type));
			} catch (IllegalArgumentException error) {
				throw new IllegalArgumentException("Invalid reviewed CSV row " + (index + 1), error);
			}
		}
		return decisions;
	}

	private static Path option(ApplicationArguments args, String name) {
		var values = args.getOptionValues(name);
		if (values == null) {
			return null;
		}
		if (values.size() != 1 || values.get(0).isBlank()) {
			throw new IllegalArgumentException("--" + name + " requires one file path");
		}
		return Path.of(values.get(0));
	}

	record ReviewedDecision(long scholarshipId, int version, ScholarshipNoticeType type) { }
}
