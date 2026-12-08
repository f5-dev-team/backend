package com.f5.scholarship_backend.domain.student;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import com.f5.scholarship_backend.domain.user.entity.User;
import com.f5.scholarship_backend.domain.user.enums.UserRole;
import com.f5.scholarship_backend.domain.user.repository.UserRepository;
import com.f5.scholarship_backend.global.security.JwtTokenProvider;
import com.jayway.jsonpath.JsonPath;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.aMapWithSize;
import static org.hamcrest.Matchers.endsWith;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest(properties = "student-profile.department-max-grades.CS=4")
@AutoConfigureMockMvc
@ActiveProfiles("test")
class StudentProfileApiIntegrationTest {
	private static final String PROFILE_URL = "/api/v1/users/me/student-profile";
	private static final String USERS_URL = "/api/v1/users";
	private static final String PASSWORD = "Secure-Pass1!";

	@Autowired
	private MockMvc mockMvc;
	@Autowired
	private JdbcTemplate jdbc;
	@Autowired
	private UserRepository users;
	@Autowired
	private PasswordEncoder passwordEncoder;
	@Autowired
	private JwtTokenProvider tokenProvider;
	@Autowired
	private Clock clock;

	private final List<Long> createdUserIds = new ArrayList<>();

	@AfterEach
	void removeTestAccounts() {
		for (Long userId : createdUserIds) {
			jdbc.update("DELETE FROM student_profiles WHERE user_id = ?", userId);
		}
		users.deleteAllById(createdUserIds);
		createdUserIds.clear();
	}

	@Test
	void registersAndPersistsIsolatedProfilesWithExpectedVersionsAndResponses() throws Exception {
		AuthenticatedUser first = registerAndLogin("first");
		AuthenticatedUser second = registerAndLogin("second");

		mockMvc.perform(get(PROFILE_URL).header("Authorization", first.authorization()))
				.andExpect(status().isNotFound())
				.andExpect(jsonPath("$.code").value("RESOURCE_NOT_FOUND"));

		mockMvc.perform(put(PROFILE_URL).header("Authorization", first.authorization())
						.contentType(MediaType.APPLICATION_JSON).content(profile(750)))
				.andExpect(status().isCreated())
				.andExpect(header().string("Cache-Control", "no-store"))
				.andExpect(jsonPath("$.data.version").value(1));
		assertThat(jdbc.queryForObject("SELECT version FROM student_profiles WHERE user_id = ?",
				Long.class, Long.valueOf(first.userId()))).isEqualTo(1L);
		assertThat(jdbc.queryForObject("SELECT volunteer_minutes FROM student_profiles WHERE user_id = ?",
				Long.class, Long.valueOf(first.userId()))).isEqualTo(750L);

		mockMvc.perform(get(PROFILE_URL).header("Authorization", first.authorization()))
				.andExpect(status().isOk())
				.andExpect(header().string("Cache-Control", "no-store"))
				.andExpect(jsonPath("$.data", aMapWithSize(14)))
				.andExpect(jsonPath("$.data.departmentCode").value("CS"))
				.andExpect(jsonPath("$.data.previousSemesterGpa").value(org.hamcrest.Matchers.nullValue()))
				.andExpect(jsonPath("$.data.specialEligibility").value(org.hamcrest.Matchers.nullValue()))
				.andExpect(jsonPath("$.data.gender").value(org.hamcrest.Matchers.nullValue()))
				.andExpect(jsonPath("$.data.updatedAt", endsWith("+09:00")));

		mockMvc.perform(get(PROFILE_URL).header("Authorization", second.authorization()))
				.andExpect(status().isNotFound());
		mockMvc.perform(put(PROFILE_URL).header("Authorization", second.authorization())
						.contentType(MediaType.APPLICATION_JSON).content(profile(333)))
				.andExpect(status().isCreated())
				.andExpect(jsonPath("$.data.version").value(1));
		mockMvc.perform(get(PROFILE_URL).header("Authorization", second.authorization()))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.data.volunteerMinutes").value(333));
		mockMvc.perform(get(PROFILE_URL).header("Authorization", first.authorization()))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.data.volunteerMinutes").value(750));

		mockMvc.perform(put(PROFILE_URL).header("Authorization", first.authorization())
						.contentType(MediaType.APPLICATION_JSON).content(profile(0)))
				.andExpect(status().isOk())
				.andExpect(header().string("Cache-Control", "no-store"))
				.andExpect(jsonPath("$.data.version").value(2));
		assertThat(jdbc.queryForObject("SELECT version FROM student_profiles WHERE user_id = ?",
				Long.class, Long.valueOf(first.userId()))).isEqualTo(2L);
		assertThat(jdbc.queryForObject("SELECT volunteer_minutes FROM student_profiles WHERE user_id = ?",
				Long.class, Long.valueOf(first.userId()))).isZero();
		mockMvc.perform(get(PROFILE_URL).header("Authorization", first.authorization()))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.data.version").value(2))
				.andExpect(jsonPath("$.data.volunteerMinutes").value(0));
	}

	@Test
	void distinguishesOmittedAndExplicitNullNationalityAndRejectsUnsupportedValues() throws Exception {
		AuthenticatedUser user = registerAndLogin("nationality");
		String profile = profile(750);
		mockMvc.perform(put(PROFILE_URL).header("Authorization", user.authorization())
						.contentType(MediaType.APPLICATION_JSON)
						.content(profile.replace("\"gender\":null", "\"gender\":null,\"nationalityType\":\"KOREAN\"")))
				.andExpect(status().isCreated())
				.andExpect(jsonPath("$.data.nationalityType").value("KOREAN"));
		mockMvc.perform(put(PROFILE_URL).header("Authorization", user.authorization())
						.contentType(MediaType.APPLICATION_JSON).content(profile))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.data.nationalityType").value("KOREAN"))
				.andExpect(jsonPath("$.data.version").value(1));
		mockMvc.perform(put(PROFILE_URL).header("Authorization", user.authorization())
						.contentType(MediaType.APPLICATION_JSON)
						.content(profile.replace("\"gender\":null", "\"gender\":null,\"nationalityType\":\"FOREIGNER\"")))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.data.nationalityType").value("FOREIGNER"))
				.andExpect(jsonPath("$.data.version").value(2));
		mockMvc.perform(get(PROFILE_URL).header("Authorization", user.authorization()))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.data.nationalityType").value("FOREIGNER"));
		for (String invalid : List.of("0", "\"UNKNOWN\"")) {
			mockMvc.perform(put(PROFILE_URL).header("Authorization", user.authorization())
							.contentType(MediaType.APPLICATION_JSON)
							.content(profile.replace("\"gender\":null", "\"gender\":null,\"nationalityType\":" + invalid)))
					.andExpect(status().isBadRequest());
		}
		mockMvc.perform(put(PROFILE_URL).header("Authorization", user.authorization())
						.contentType(MediaType.APPLICATION_JSON)
						.content(profile.replace("\"gender\":null", "\"gender\":null,\"nationalityType\":null")))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.data.nationalityType").value(org.hamcrest.Matchers.nullValue()))
				.andExpect(jsonPath("$.data.version").value(3));
	}

	@Test
	void repeatedIdenticalProfileSaveKeepsVersionAndUpdatedAt() throws Exception {
		AuthenticatedUser user = registerAndLogin("idempotent");
		mockMvc.perform(put(PROFILE_URL).header("Authorization", user.authorization())
						.contentType(MediaType.APPLICATION_JSON).content(profile(750)))
				.andExpect(status().isCreated())
				.andExpect(jsonPath("$.data.version").value(1));
		jdbc.update("UPDATE student_profiles SET updated_at = ? WHERE user_id = ?",
				java.sql.Timestamp.from(Instant.parse("2026-01-01T00:00:00Z")), Long.valueOf(user.userId()));
		String expectedUpdatedAt = "2026-01-01T09:00:00+09:00";
		mockMvc.perform(get(PROFILE_URL).header("Authorization", user.authorization()))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.data.version").value(1))
				.andExpect(jsonPath("$.data.updatedAt").value(expectedUpdatedAt));

		mockMvc.perform(put(PROFILE_URL).header("Authorization", user.authorization())
						.contentType(MediaType.APPLICATION_JSON).content(profile(750)))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.data.version").value(1))
				.andExpect(jsonPath("$.data.updatedAt").value(expectedUpdatedAt));

		assertThat(jdbc.queryForObject("SELECT version FROM student_profiles WHERE user_id = ?",
				Long.class, Long.valueOf(user.userId()))).isEqualTo(1L);
		assertThat(jdbc.queryForObject("SELECT updated_at FROM student_profiles WHERE user_id = ?",
				java.sql.Timestamp.class, Long.valueOf(user.userId())).toInstant())
				.isEqualTo(Instant.parse("2026-01-01T00:00:00Z"));
	}

	@Test
	void validatesDepartmentIncomeBirthDateAndResidenceBoundaries() throws Exception {
		AuthenticatedUser user = registerAndLogin("validation");

		mockMvc.perform(put(PROFILE_URL).header("Authorization", user.authorization())
						.contentType(MediaType.APPLICATION_JSON)
						.content(profile("CS", 750, 4, 2026, "TEN_BRACKETS", "10",
								"2004-06-01", "41", "41130")))
				.andExpect(status().isCreated())
				.andExpect(jsonPath("$.data.grade").value(4));
		mockMvc.perform(put(PROFILE_URL).header("Authorization", user.authorization())
						.contentType(MediaType.APPLICATION_JSON)
						.content(profile("CS", 750, 4, 2027, "FIVE_GROUPS", "마",
								"2004-06-01", "41", "41130")))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.data.incomeAssessment.year").value(2027));

		mockMvc.perform(put(PROFILE_URL).header("Authorization", user.authorization())
						.contentType(MediaType.APPLICATION_JSON)
						.content(profile("ARCHITECTURE", 750, 5, 2026, "TEN_BRACKETS", "4",
								"2004-06-01", "41", "41130")))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.data.departmentCode").value("ARCHITECTURE"))
				.andExpect(jsonPath("$.data.grade").value(5));
		assertProfileValidationError(user, profile("ARCHITECTURE", 750, 6, 2026, "TEN_BRACKETS", "4",
				"2004-06-01", "41", "41130"));
		assertProfileValidationError(user, profile("CS", 750, 5, 2026, "TEN_BRACKETS", "4",
				"2004-06-01", "41", "41130"));
		assertProfileValidationError(user, profile("BIO", 750, 3, 2026, "TEN_BRACKETS", "4",
				"2004-06-01", "41", "41130"));
		assertProfileValidationError(user, profile("CS", 750, 3, 2026, "FIVE_GROUPS", "가",
				"2004-06-01", "41", "41130"));
		assertProfileValidationError(user, profile("CS", 750, 3, 2027, "TEN_BRACKETS", "4",
				"2004-06-01", "41", "41130"));
		String futureBirthDate = LocalDate.now(clock.withZone(ZoneId.of("Asia/Seoul"))).plusDays(1).toString();
		assertProfileValidationError(user, profile("CS", 750, 3, 2026, "TEN_BRACKETS", "4",
				futureBirthDate, "41", "41130"));
		assertProfileValidationError(user, profile("CS", 750, 3, 2026, "TEN_BRACKETS", "4",
				"2004-06-01", "99", "41130"));
		assertProfileValidationError(user, profile("CS", 750, 3, 2026, "TEN_BRACKETS", "4",
				"2004-06-01", "41", "41999"));
	}

	@Test
	void openApiDocumentsProblemDetailsForMemberAuthAndProfileErrors() throws Exception {
		String openApi = mockMvc.perform(get("/v3/api-docs"))
				.andExpect(status().isOk())
				.andReturn().getResponse().getContentAsString();

		assertOperationId(openApi, "/api/v1/sessions", "post", "login");
		assertOperationId(openApi, "/api/v1/admin/sessions", "post", "loginAdmin");
		assertOperationId(openApi, "/api/v1/users", "post", "createUser");
		assertOperationId(openApi, "/api/v1/users/email-availability", "get", "checkEmailAvailability");
		assertOperationId(openApi, PROFILE_URL, "get", "getStudentProfile");
		assertOperationId(openApi, PROFILE_URL, "put", "saveStudentProfile");

		assertProblemSchema(openApi, "/api/v1/sessions", "post", "400");
		assertProblemSchema(openApi, "/api/v1/sessions", "post", "401");
		assertProblemSchema(openApi, "/api/v1/admin/sessions", "post", "400");
		assertProblemSchema(openApi, "/api/v1/admin/sessions", "post", "401");
		assertProblemSchema(openApi, "/api/v1/admin/sessions", "post", "403");
		assertProblemSchema(openApi, "/api/v1/users", "post", "400");
		assertProblemSchema(openApi, "/api/v1/users", "post", "409");
		assertProblemSchema(openApi, "/api/v1/users/email-availability", "get", "400");
		assertProblemSchema(openApi, PROFILE_URL, "get", "400");
		assertProblemSchema(openApi, PROFILE_URL, "get", "401");
		assertProblemSchema(openApi, PROFILE_URL, "get", "403");
		assertProblemSchema(openApi, PROFILE_URL, "get", "404");
		assertProblemSchema(openApi, PROFILE_URL, "put", "400");
		assertProblemSchema(openApi, PROFILE_URL, "put", "401");
		assertProblemSchema(openApi, PROFILE_URL, "put", "403");
		assertProblemSchema(openApi, PROFILE_URL, "put", "409");
	}

	@Test
	void enforcesAuthenticationRoleAndQueryContract() throws Exception {
		AuthenticatedUser user = registerAndLogin("contract");
		User admin = users.saveAndFlush(User.create("profile.admin@gachon.ac.kr",
				passwordEncoder.encode(PASSWORD), UserRole.ADMIN, "관리자", Instant.now(), false));
		createdUserIds.add(admin.getId());
		String adminToken = login("/api/v1/admin/sessions", admin.getEmail());

		mockMvc.perform(get(PROFILE_URL).param("unexpected", "value")
						.header("Authorization", user.authorization()))
				.andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.code").value("VALIDATION_ERROR"));
		mockMvc.perform(get(PROFILE_URL))
				.andExpect(status().isUnauthorized())
				.andExpect(jsonPath("$.code").value("TOKEN_INVALID"));
		mockMvc.perform(get(PROFILE_URL).header("Authorization", "Bearer " + adminToken))
				.andExpect(status().isForbidden())
				.andExpect(jsonPath("$.code").value("FORBIDDEN"));

		mockMvc.perform(get(PROFILE_URL).header("Authorization",
						"Bearer " + tokenProvider.createAccessToken("not-a-number", UserRole.USER)))
				.andExpect(status().isUnauthorized())
				.andExpect(jsonPath("$.code").value("TOKEN_INVALID"));
		mockMvc.perform(get(PROFILE_URL).header("Authorization",
						"Bearer " + tokenProvider.createAccessToken("9223372036854775807", UserRole.USER)))
				.andExpect(status().isUnauthorized())
				.andExpect(jsonPath("$.code").value("TOKEN_INVALID"));
	}

	private AuthenticatedUser registerAndLogin(String suffix) throws Exception {
		String email = "profile." + suffix + "@gachon.ac.kr";
		mockMvc.perform(post(USERS_URL).contentType(MediaType.APPLICATION_JSON).content("""
						{"email":"%s","password":"%s","nickname":"학생%s",
						"serviceTermsAgreed":true,"privacyPolicyAgreed":true}
						""".formatted(email, PASSWORD, suffix)))
				.andExpect(status().isCreated());
		String token = login("/api/v1/sessions", email);
		String userId = users.findByEmail(email).orElseThrow().getId().toString();
		createdUserIds.add(Long.valueOf(userId));
		return new AuthenticatedUser(userId, token);
	}

	private String login(String path, String email) throws Exception {
		var result = mockMvc.perform(post(path).contentType(MediaType.APPLICATION_JSON)
						.content("""
								{"email":"%s","password":"%s"}
								""".formatted(email, PASSWORD)))
				.andExpect(status().isOk())
				.andReturn();
		return JsonPath.read(result.getResponse().getContentAsString(), "$.data.accessToken");
	}

	private String profile(long volunteerMinutes) {
		return profile("CS", volunteerMinutes, 3, 2026, "TEN_BRACKETS", "4",
				"2004-06-01", "41", "41130");
	}

	private String profile(String departmentCode, long volunteerMinutes, int grade, int incomeYear,
			String incomeScale, String incomeBracket, String birthDate, String sidoCode, String sigunguCode) {
		return """
				{"departmentCode":"%s","grade":%d,"enrollmentStatus":"ENROLLED",
				"cumulativeGpa":3.30,"previousSemesterGpa":null,
				"incomeAssessment":{"status":"CALCULATED","year":%d,"semester":2,
				"scale":"%s","bracket":"%s"},
				"specialEligibility":null,"volunteerMinutes":%d,"birthDate":"%s",
				"residence":{"status":"REGISTERED","sidoCode":"%s","sigunguCode":"%s"},
				"gender":null}
				""".formatted(departmentCode, grade, incomeYear, incomeScale, incomeBracket,
				volunteerMinutes, birthDate, sidoCode, sigunguCode);
	}

	private void assertProfileValidationError(AuthenticatedUser user, String body) throws Exception {
		mockMvc.perform(put(PROFILE_URL).header("Authorization", user.authorization())
						.contentType(MediaType.APPLICATION_JSON).content(body))
				.andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.code").value("VALIDATION_ERROR"));
	}

	private void assertOperationId(String openApi, String path, String method, String operationId) {
		String actual = JsonPath.read(openApi, "$.paths['" + path + "']." + method + ".operationId");
		assertThat(actual).isEqualTo(operationId);
	}

	private void assertProblemSchema(String openApi, String path, String method, String statusCode) {
		String schemaRef = JsonPath.read(openApi, "$.paths['" + path + "']." + method + ".responses['" + statusCode
				+ "'].content['application/problem+json'].schema['$ref']");
		assertThat(schemaRef).isEqualTo("#/components/schemas/ApiProblem");
	}

	private record AuthenticatedUser(String userId, String token) {
		private String authorization() {
			return "Bearer " + token;
		}
	}
}
