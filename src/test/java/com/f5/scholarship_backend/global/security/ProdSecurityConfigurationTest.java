package com.f5.scholarship_backend.global.security;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.web.cors.CorsConfiguration;
import org.springframework.web.cors.CorsConfigurationSource;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.options;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest(properties = {
		"CORS_ALLOWED_ORIGINS=https://frontend.example",
		"JWT_SECRET=MDEyMzQ1Njc4OWFiY2RlZjAxMjM0NTY3ODlhYmNkZWY=",
		"JWT_ACCESS_TOKEN_EXPIRATION_SECONDS=3600",
		"DB_URL=jdbc:h2:mem:prodSecurityTest;DB_CLOSE_DELAY=-1",
		"DB_USERNAME=sa",
		"DB_PASSWORD=",
		"spring.datasource.driver-class-name=org.h2.Driver",
		"spring.flyway.enabled=false",
		"spring.jpa.hibernate.ddl-auto=create-drop",
		"analysis.worker.enabled=false",
		"crawler.enabled=false"
})
@AutoConfigureMockMvc
@ActiveProfiles("prod")
class ProdSecurityConfigurationTest {
	private static final String ALLOWED_ORIGIN = "https://frontend.example";

	@Autowired
	private MockMvc mockMvc;

	@Autowired
	private CorsConfigurationSource corsConfigurationSource;

	@Test
	void corsPreflightAllowsConfiguredOriginAndExposesRequiredResponseHeaders() throws Exception {
		mockMvc.perform(options("/api/v1/users/me/student-profile")
						.header("Origin", ALLOWED_ORIGIN)
						.header("Access-Control-Request-Method", "GET"))
				.andExpect(status().isOk())
				.andExpect(header().string("Access-Control-Allow-Origin", ALLOWED_ORIGIN))
				.andExpect(header().string("Access-Control-Expose-Headers", containsString("Location")))
				.andExpect(header().string("Access-Control-Expose-Headers", containsString("Retry-After")));

		CorsConfiguration corsConfiguration = corsConfigurationSource.getCorsConfiguration(
				new MockHttpServletRequest("GET", "/api/v1/users/me/student-profile"));
		assertThat(corsConfiguration).isNotNull();
		assertThat(corsConfiguration.getExposedHeaders()).contains("Location", "Retry-After");
	}

	@Test
	void swaggerAndOpenApiPathsAreDeniedInProd() throws Exception {
		for (String path : new String[]{"/v3/api-docs", "/swagger-ui/index.html", "/swagger-ui.html"}) {
			mockMvc.perform(get(path))
					.andExpect(status().isUnauthorized())
					.andExpect(header().string("Cache-Control", "no-store"));
		}
	}

	@Test
	void prodHealthResponseStillExposesCorsHeadersToAllowedOrigin() throws Exception {
		mockMvc.perform(get("/actuator/health").header("Origin", ALLOWED_ORIGIN))
				.andExpect(status().isOk())
				.andExpect(header().string("Access-Control-Expose-Headers",
						containsString("Location")))
				.andExpect(header().string("Access-Control-Expose-Headers",
						containsString("Retry-After")));
	}
}
