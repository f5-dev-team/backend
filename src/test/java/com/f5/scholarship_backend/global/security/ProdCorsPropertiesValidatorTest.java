package com.f5.scholarship_backend.global.security;

import org.junit.jupiter.api.Test;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.test.context.ConfigDataApplicationContextInitializer;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;

import static org.assertj.core.api.Assertions.assertThat;

class ProdCorsPropertiesValidatorTest {
	private final ApplicationContextRunner contextRunner = new ApplicationContextRunner()
			.withInitializer(context -> context.getEnvironment().setActiveProfiles("prod"))
			.withUserConfiguration(CorsValidationConfiguration.class);

	@Test
	void failsStartupWhenAllowedOriginsAreMissing() {
		contextRunner.run(context -> {
			assertThat(context.getStartupFailure()).hasRootCauseInstanceOf(IllegalStateException.class);
			assertThat(context.getStartupFailure()).hasStackTraceContaining("CORS_ALLOWED_ORIGINS");
		});
	}

	@Test
	void failsStartupWhenProdConfigurationHasNoCorsEnvironmentVariable() {
		new ApplicationContextRunner()
				.withInitializer(new ConfigDataApplicationContextInitializer())
				.withPropertyValues(
						"spring.profiles.active=prod",
						"CORS_ALLOWED_ORIGINS=",
						"JWT_SECRET=MDEyMzQ1Njc4OWFiY2RlZjAxMjM0NTY3ODlhYmNkZWY=",
						"JWT_ACCESS_TOKEN_EXPIRATION_SECONDS=3600",
						"DB_URL=jdbc:h2:mem:prodCorsMissingOrigin;DB_CLOSE_DELAY=-1",
						"DB_USERNAME=sa",
						"DB_PASSWORD=",
						"spring.datasource.driver-class-name=org.h2.Driver",
						"spring.flyway.enabled=false",
						"spring.jpa.hibernate.ddl-auto=create-drop")
				.withUserConfiguration(CorsValidationConfiguration.class)
				.run(context -> {
					assertThat(context.getStartupFailure()).hasRootCauseInstanceOf(IllegalStateException.class);
					assertThat(context.getStartupFailure()).hasStackTraceContaining("CORS_ALLOWED_ORIGINS");
				});
	}

	@Test
	void failsStartupWhenAllowedOriginsContainOnlyWhitespace() {
		contextRunner.withPropertyValues("cors.allowed-origins=   ").run(context -> {
			assertThat(context.getStartupFailure()).hasRootCauseInstanceOf(IllegalStateException.class);
			assertThat(context.getStartupFailure()).hasStackTraceContaining("CORS_ALLOWED_ORIGINS");
		});
	}

	@Test
	void startsWhenAllowedOriginsAreConfigured() {
		contextRunner.withPropertyValues("cors.allowed-origins=https://frontend.example")
				.run(context -> assertThat(context).hasNotFailed());
	}

	@Configuration(proxyBeanMethods = false)
	@EnableConfigurationProperties(CorsProperties.class)
	@Import(ProdCorsPropertiesValidator.class)
	static class CorsValidationConfiguration {
	}
}
