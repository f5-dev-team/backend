package com.f5.scholarship_backend.global.security;

import java.util.List;

import org.springframework.beans.factory.InitializingBean;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;

@ConfigurationProperties(prefix = "cors")
public record CorsProperties(List<String> allowedOrigins) {
	public CorsProperties {
		allowedOrigins = allowedOrigins == null ? List.of() : allowedOrigins.stream()
				.filter(origin -> origin != null && !origin.isBlank())
				.map(String::trim)
				.toList();
		if (allowedOrigins.stream().anyMatch(origin -> origin.contains("*"))) {
			throw new IllegalArgumentException("CORS 와일드카드 출처는 허용되지 않습니다.");
		}
	}
}

@Component
@Profile("prod")
class ProdCorsPropertiesValidator implements InitializingBean {
	private final CorsProperties corsProperties;

	ProdCorsPropertiesValidator(CorsProperties corsProperties) {
		this.corsProperties = corsProperties;
	}

	@Override
	public void afterPropertiesSet() {
		if (corsProperties.allowedOrigins().isEmpty()) {
			throw new IllegalStateException(
					"CORS_ALLOWED_ORIGINS must contain at least one allowed origin when the prod profile is active.");
		}
	}
}
