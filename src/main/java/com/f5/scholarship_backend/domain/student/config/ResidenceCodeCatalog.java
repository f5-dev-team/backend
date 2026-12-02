package com.f5.scholarship_backend.domain.student.config;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;
import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Component;

@Component
public class ResidenceCodeCatalog {
	private final Map<String, Region> regions;

	public ResidenceCodeCatalog() throws IOException {
		var resource = new ClassPathResource("student/residence-codes.tsv");
		var loaded = new HashMap<String, Region>();
		try (var reader = new BufferedReader(new InputStreamReader(resource.getInputStream(), StandardCharsets.UTF_8))) {
			for (var line : reader.lines().filter(row -> !row.isBlank() && !row.startsWith("#")).toList()) {
				var columns = line.split("\\t", 2);
				String code = columns[0];
				String name = columns[1];
				String sidoCode = code.substring(0, 2);
				loaded.put(code, new Region(code, name));
				loaded.putIfAbsent(sidoCode, new Region(sidoCode, name.split(" ", 2)[0]));
			}
		}
		regions = Map.copyOf(loaded);
		if (regions.isEmpty()) {
			throw new IllegalStateException("시·군·구 코드 목록이 비어 있습니다.");
		}
	}

	public boolean contains(String sidoCode, String sigunguCode) {
		return sidoCode != null && sigunguCode != null
				&& sidoCode.length() == 2 && sigunguCode.length() == 5
				&& sigunguCode.startsWith(sidoCode) && regions.containsKey(sigunguCode);
	}

	public Optional<Region> resolve(String nameOrCode) {
		String value = nameOrCode.strip().replaceAll("(?U)\\s+", " ");
		var byCode = regions.get(value);
		if (byCode != null) {
			return Optional.of(byCode);
		}
		var matched = regions.values().stream().filter(region -> matchesName(region, value)).limit(2).toList();
		return matched.size() == 1 ? Optional.of(matched.get(0)) : Optional.empty();
	}

	private boolean matchesName(Region region, String value) {
		if (region.code().length() == 2) {
			return region.name().equals(value);
		}
		String name = region.name();
		if (name.equals(regions.get(region.code().substring(0, 2)).name())) {
			return false;
		}
		return name.equals(value) || name.substring(name.indexOf(' ') + 1).equals(value)
				|| name.substring(name.lastIndexOf(' ') + 1).equals(value);
	}

	public record Region(String code, String name) {
		public boolean includes(Region address) {
			if (code.length() == 2) {
				return address.code().startsWith(code);
			}
			return code.equals(address.code()) || address.name().startsWith(name + " ");
		}
	}
}
