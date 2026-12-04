package com.f5.scholarship_backend.domain.analysis.service;

import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Pattern;
import com.f5.scholarship_backend.domain.student.config.ResidenceCodeCatalog;
import com.f5.scholarship_backend.domain.student.config.ResidenceCodeCatalog.Region;
import tools.jackson.databind.JsonNode;

/** Confirms the region and duration against the full eligibility quote. */
final class ResidenceRule {
	private static final String DURATION = "1\\s*년\\s*이상";
	private static final String REGION = "(?<region>.+?)";
	private static final String REGISTRATION =
			"주민\\s*등록(?:이|을)?\\s*(?:(?:되어\\s*있는|된|한|둔)\\s*(?:자|학생))?";
	private static final List<Pattern> TARGETS = List.of(
			target(REGION + "(?:에|에서)?\\s*" + DURATION + "\\s*" + REGISTRATION),
			target(DURATION + "\\s*" + REGION + "(?:에|에서)?\\s*" + REGISTRATION));
	private static final Pattern ALTERNATIVES = Pattern.compile("(?U)\\s*[,，·ㆍ/]\\s*|\\s+(?:또는|혹은)\\s+");

	private ResidenceRule() { }

	static Set<Region> confirmedTargets(ResidenceCodeCatalog catalog, List<JsonNode> expected, String quote) {
		if (quote == null || expected.isEmpty()) {
			return Set.of();
		}
		var regions = new HashSet<Region>();
		for (JsonNode option : expected) {
			var region = option.isString() ? catalog.resolve(option.asString()) : Optional.<Region>empty();
			if (region.isEmpty()) {
				return Set.of();
			}
			regions.add(region.orElseThrow());
		}

		for (var pattern : TARGETS) {
			var matcher = pattern.matcher(quote);
			if (matcher.matches() && regions.equals(resolveNames(catalog, matcher.group("region")))) {
				return regions;
			}
		}
		return Set.of();
	}

	private static Set<Region> resolveNames(ResidenceCodeCatalog catalog, String names) {
		var regions = new HashSet<Region>();
		for (String name : ALTERNATIVES.split(names, -1)) {
			var region = catalog.resolve(name);
			if (region.isEmpty()) {
				return Set.of();
			}
			regions.add(region.orElseThrow());
		}
		return regions;
	}

	private static Pattern target(String rule) {
		return Pattern.compile("(?U)\\s*(?:(?:지원\\s*)?대상\\s*[:：]\\s*)?" + rule + "\\s*[.。]?\\s*");
	}
}
