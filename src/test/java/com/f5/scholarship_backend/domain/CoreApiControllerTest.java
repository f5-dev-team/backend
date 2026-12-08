package com.f5.scholarship_backend.domain;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.stream.Stream;

import com.f5.scholarship_backend.domain.analysis.controller.AnalysisController;
import com.f5.scholarship_backend.domain.analysis.dto.AnalysisCreateResponse;
import com.f5.scholarship_backend.domain.analysis.enums.AnalysisStatus;
import com.f5.scholarship_backend.domain.analysis.service.AnalysisService;
import com.f5.scholarship_backend.domain.student.controller.StudentProfileController;
import com.f5.scholarship_backend.domain.student.dto.StudentProfileResponse;
import com.f5.scholarship_backend.domain.student.dto.StudentProfileSaveRequest;
import com.f5.scholarship_backend.domain.student.dto.StudentProfileSaveRequest.IncomeAssessment;
import com.f5.scholarship_backend.domain.student.dto.StudentProfileSaveRequest.IncomeScale;
import com.f5.scholarship_backend.domain.student.dto.StudentProfileSaveRequest.IncomeStatus;
import com.f5.scholarship_backend.domain.student.dto.StudentProfileSaveRequest.Residence;
import com.f5.scholarship_backend.domain.student.dto.StudentProfileSaveRequest.ResidenceStatus;
import com.f5.scholarship_backend.domain.student.enums.EnrollmentStatus;
import com.f5.scholarship_backend.domain.student.service.StudentProfileSaveResult;
import com.f5.scholarship_backend.domain.student.service.StudentProfileService;
import com.f5.scholarship_backend.global.config.JsonConfig;
import com.f5.scholarship_backend.global.config.RequestIdFilter;
import com.f5.scholarship_backend.global.exception.BusinessException;
import com.f5.scholarship_backend.global.exception.ErrorCode;
import com.f5.scholarship_backend.global.logging.StructuredLogWriter;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.boot.webmvc.test.autoconfigure.MockMvcBuilderCustomizer;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.context.ActiveProfiles;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ObjectNode;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@WebMvcTest({StudentProfileController.class, AnalysisController.class})
@AutoConfigureMockMvc(addFilters = false)
@Import({JsonConfig.class, StructuredLogWriter.class, CoreApiControllerTest.TestMockMvcConfiguration.class})
@ActiveProfiles("test")
class CoreApiControllerTest {
	@TestConfiguration(proxyBeanMethods = false)
	static class TestMockMvcConfiguration {
		@Bean
		MockMvcBuilderCustomizer requestIdFilterForControllerTest(JsonMapper mapper) {
			StructuredLogWriter logWriter = new StructuredLogWriter(mapper, "backend", "api", "test", "backend-01");
			return builder -> builder.addFilters(new RequestIdFilter(logWriter));
		}
	}

	private static final String PROFILE_URL = "/api/v1/users/me/student-profile";
	private static final String ANALYSIS_URL = "/api/v1/analyses";
	private static final String PROFILE = """
			{"departmentCode":"CS","grade":3,"enrollmentStatus":"ENROLLED",
			"cumulativeGpa":3.3,"previousSemesterGpa":3.6,
			"incomeAssessment":{"status":"CALCULATED","year":2026,"semester":2,"scale":"TEN_BRACKETS","bracket":"4"},
			"specialEligibility":null,"volunteerMinutes":1200,"birthDate":"2004-06-01",
			"residence":{"status":"REGISTERED","sidoCode":"41","sigunguCode":"41130"},"gender":null}
			""";
	private static final OffsetDateTime TIME = OffsetDateTime.parse("2026-10-14T09:00:00+09:00");

	@Autowired
	private MockMvc mockMvc;
	@Autowired
	private JsonMapper mapper;
	@MockitoBean
	private StudentProfileService studentProfileService;
	@MockitoBean
	private AnalysisService analysisService;

	@ParameterizedTest
	@ValueSource(booleans = {true, false})
	void saveUsesServiceCreationFlagAndAuthenticatedUser(boolean created) throws Exception {
		var response = profileResponse();
		when(studentProfileService.save(eq("101"), any())).thenReturn(new StudentProfileSaveResult(response, created));
		var result = mockMvc.perform(put(PROFILE_URL).principal(() -> "101")
						.contentType(MediaType.APPLICATION_JSON).content(PROFILE))
				.andExpect(status().is(created ? 201 : 200))
				.andExpect(header().string("Cache-Control", "no-store"))
				.andExpect(jsonPath("$.data.departmentCode").value("CS"))
				.andExpect(jsonPath("$.data.version").value(7))
				.andExpect(jsonPath("$.data.updatedAt").isString())
				.andExpect(jsonPath("$.data", hasKey("gender")))
				.andExpect(jsonPath("$.data.gender").value(nullValue()))
				.andExpect(jsonPath("$.meta.requestId").value(startsWith("req-")))
				.andReturn();
		assertThat(result.getResponse().getContentAsString())
				.contains(result.getResponse().getHeader("X-Request-Id"));
		var captor = ArgumentCaptor.forClass(StudentProfileSaveRequest.class);
		verify(studentProfileService).save(eq("101"), captor.capture());
		assertThat(captor.getValue().cumulativeGpa()).isEqualByComparingTo("3.3");
		assertThat(captor.getValue().gender()).isNull();
	}

	@Test
	void explicitlyNullFieldsAreAccepted() throws Exception {
		ObjectNode body = (ObjectNode) mapper.readTree(PROFILE);
		body.propertyNames().forEach(name -> body.putNull(name));
		var response = new StudentProfileResponse(null, null, null, null, null, null, null, null, null, null, null, null, 1, TIME);
		when(studentProfileService.save(eq("101"), any())).thenReturn(new StudentProfileSaveResult(response, true));
		mockMvc.perform(put(PROFILE_URL).principal(() -> "101").contentType(MediaType.APPLICATION_JSON)
						.content(body.toString()))
				.andExpect(status().isCreated())
				.andExpect(jsonPath("$.data", aMapWithSize(14)))
				.andExpect(jsonPath("$.data.grade").value(nullValue()));
	}

	@Test
	void getsOwnProfileWithNoStoreAndExplicitNullFields() throws Exception {
		when(studentProfileService.findForUser("101")).thenReturn(java.util.Optional.of(profileResponse()));
		mockMvc.perform(get(PROFILE_URL).principal(() -> "101"))
				.andExpect(status().isOk())
				.andExpect(header().string("Cache-Control", "no-store"))
				.andExpect(jsonPath("$.data", aMapWithSize(14)))
				.andExpect(jsonPath("$.data.gender").value(nullValue()))
				.andExpect(jsonPath("$.data.version").value(7));
		verify(studentProfileService).findForUser("101");
	}

	@ParameterizedTest
	@ValueSource(strings = {"departmentCode", "grade", "enrollmentStatus", "cumulativeGpa",
			"previousSemesterGpa", "incomeAssessment", "specialEligibility", "volunteerMinutes", "birthDate",
			"residence", "gender"})
	void everyProfileFieldMustBePresent(String field) throws Exception {
		ObjectNode body = (ObjectNode) mapper.readTree(PROFILE);
		body.remove(field);
		assertProfileBadRequest(body.toString());
	}

	@ParameterizedTest
	@MethodSource("invalidProfileFields")
	void rejectsInvalidProfileField(String field, String jsonValue) throws Exception {
		ObjectNode body = (ObjectNode) mapper.readTree(PROFILE);
		body.set(field, mapper.readTree(jsonValue));
		assertProfileBadRequest(body.toString());
	}

	static Stream<Arguments> invalidProfileFields() {
		return Stream.of(
				Arguments.of("departmentCode", "\"\""), Arguments.of("departmentCode", "\"   \""),
				Arguments.of("departmentCode", "123"), Arguments.of("residence", "true"),
				Arguments.of("grade", "0"), Arguments.of("grade", "65536"),
				Arguments.of("grade", "1.5"), Arguments.of("grade", "\"3\""),
				Arguments.of("birthDate", "\"2020-02-30\""),
				Arguments.of("incomeAssessment", "{\"status\":\"CALCULATED\",\"year\":2027,\"semester\":1,\"scale\":\"TEN_BRACKETS\",\"bracket\":\"4\"}"),
				Arguments.of("residence", "{\"status\":\"REGISTERED\",\"sidoCode\":\"41\",\"sigunguCode\":\"11110\"}"),
				Arguments.of("residence", "{\"status\":\"UNKNOWN\",\"sidoCode\":\"41\"}"),
				Arguments.of("cumulativeGpa", "-0.1"), Arguments.of("cumulativeGpa", "\"3.3\""),
				Arguments.of("cumulativeGpa", "4.51"), Arguments.of("cumulativeGpa", "3.499"),
				Arguments.of("previousSemesterGpa", "-1"), Arguments.of("volunteerMinutes", "-1"),
				Arguments.of("volunteerMinutes", "0.1"),
				Arguments.of("enrollmentStatus", "\"UNKNOWN\""), Arguments.of("enrollmentStatus", "0"),
				Arguments.of("enrollmentStatus", "\"\""), Arguments.of("gender", "\"UNKNOWN\""),
				Arguments.of("gender", "0"));
	}

	@ParameterizedTest
	@ValueSource(strings = {"userId", "version", "updatedAt", "unknownField"})
	void rejectsUndeclaredProfileFields(String field) throws Exception {
		ObjectNode body = (ObjectNode) mapper.readTree(PROFILE);
		body.put(field, "client-supplied");
		assertProfileBadRequest(body.toString());
	}

	@Test
	void acceptsExactGpaBoundsAndZeroVolunteerMinutes() throws Exception {
		ObjectNode body = (ObjectNode) mapper.readTree(PROFILE);
		body.put("grade", 1);
		body.put("cumulativeGpa", new BigDecimal("4.50"));
		body.put("previousSemesterGpa", 0);
		body.put("volunteerMinutes", 0);
		when(studentProfileService.save(eq("101"), any()))
				.thenReturn(new StudentProfileSaveResult(profileResponse(), false));
		mockMvc.perform(put(PROFILE_URL).principal(() -> "101").contentType(MediaType.APPLICATION_JSON)
				.content(body.toString())).andExpect(status().isOk());
	}

	@Test
	void analysisReturnsAcceptedLocationAndServiceResponse() throws Exception {
		when(analysisService.create("101", 7)).thenReturn(
				new AnalysisCreateResponse("5001", AnalysisStatus.QUEUED, 7, TIME));
		mockMvc.perform(post(ANALYSIS_URL).principal(() -> "101").contentType(MediaType.APPLICATION_JSON)
						.content("{\"profileVersion\":7}"))
				.andExpect(status().isAccepted())
				.andExpect(header().string("Location", "/api/v1/analyses/5001"))
				.andExpect(header().string("Cache-Control", "no-store"))
				.andExpect(jsonPath("$.data.analysisId").value("5001"))
				.andExpect(jsonPath("$.data.status").value("QUEUED"))
				.andExpect(jsonPath("$.data.profileVersion").value(7))
				.andExpect(jsonPath("$.data.createdAt").isString())
				.andExpect(jsonPath("$.meta.requestId").value(startsWith("req-")));
		verify(analysisService).create("101", 7);
	}

	@ParameterizedTest
	@ValueSource(strings = {"{}", "null", "", "{", "{\"profileVersion\":null}",
			"{\"profileVersion\":0}", "{\"profileVersion\":-1}", "{\"profileVersion\":1.5}",
			"{\"profileVersion\":\"1\"}", "{\"profileVersion\":true}",
			"{\"profileVersion\":1,\"userId\":\"999\"}", "{\"profileVersion\":1} {}"})
	void invalidAnalysisBodyNeverCallsService(String body) throws Exception {
		mockMvc.perform(post(ANALYSIS_URL).principal(() -> "101").contentType(MediaType.APPLICATION_JSON).content(body))
				.andExpect(status().isBadRequest())
				.andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
				.andExpect(jsonPath("$.code").value("VALIDATION_ERROR"));
		verifyNoInteractions(analysisService);
	}

	@ParameterizedTest
	@ValueSource(strings = {"PROFILE_REQUIRED", "VERSION_CONFLICT"})
	void analysisBusinessConflictIsNotAccepted(String codeName) throws Exception {
		when(analysisService.create("101", 1)).thenThrow(new BusinessException(ErrorCode.valueOf(codeName)));
		mockMvc.perform(post(ANALYSIS_URL).principal(() -> "101").contentType(MediaType.APPLICATION_JSON)
						.content("{\"profileVersion\":1}"))
				.andExpect(status().isConflict())
				.andExpect(jsonPath("$.code").value(codeName))
				.andExpect(header().doesNotExist("Location"));
	}

	@Test
	void noPrincipalIsNotReplacedWithFakeUser() throws Exception {
		mockMvc.perform(put(PROFILE_URL).contentType(MediaType.APPLICATION_JSON).content(PROFILE))
				.andExpect(status().isUnauthorized())
				.andExpect(header().string("WWW-Authenticate", "Bearer"));
		mockMvc.perform(post(ANALYSIS_URL).contentType(MediaType.APPLICATION_JSON).content("{\"profileVersion\":1}"))
				.andExpect(status().isUnauthorized())
				.andExpect(jsonPath("$.code").value("TOKEN_INVALID"));
		verifyNoInteractions(studentProfileService, analysisService);
	}

	/** 본문이 유효할 때 인증 오류는 쿼리 파라미터 오류보다 우선하며 Service를 호출하지 않는다. */
	@ParameterizedTest
	@ValueSource(ints = {0, 1, 2, 3})
	void invalidPrincipalTakesPriorityOverUnknownQuery(int scenario) throws Exception {
		String name = switch (scenario) {
			case 1 -> null;
			case 2 -> "";
			default -> "   ";
		};
		var profile = put(PROFILE_URL).param("unexpected", "value")
				.contentType(MediaType.APPLICATION_JSON).content(PROFILE);
		var analysis = post(ANALYSIS_URL).param("unexpected", "value")
				.contentType(MediaType.APPLICATION_JSON).content("{\"profileVersion\":1}");
		if (scenario != 0) {
			profile.principal(() -> name);
			analysis.principal(() -> name);
		}
		for (var request : java.util.List.of(profile, analysis)) {
			mockMvc.perform(request)
					.andExpect(status().isUnauthorized())
					.andExpect(header().string("WWW-Authenticate", "Bearer"))
					.andExpect(jsonPath("$.code").value("TOKEN_INVALID"));
		}
		verifyNoInteractions(studentProfileService, analysisService);
	}

	@Test
	void rejectsUnknownQueryParameters() throws Exception {
		mockMvc.perform(put(PROFILE_URL).principal(() -> "101").param("userId", "999")
						.contentType(MediaType.APPLICATION_JSON).content(PROFILE))
				.andExpect(status().isBadRequest());
		mockMvc.perform(post(ANALYSIS_URL).principal(() -> "101").param("unexpected", "value")
						.contentType(MediaType.APPLICATION_JSON).content("{\"profileVersion\":1}"))
				.andExpect(status().isBadRequest());
		verifyNoInteractions(studentProfileService, analysisService);
	}

	private void assertProfileBadRequest(String body) throws Exception {
		mockMvc.perform(put(PROFILE_URL).principal(() -> "101").contentType(MediaType.APPLICATION_JSON).content(body))
				.andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.code").value("VALIDATION_ERROR"));
		verifyNoInteractions(studentProfileService);
	}

	private StudentProfileResponse profileResponse() {
		return new StudentProfileResponse("CS", 3, EnrollmentStatus.ENROLLED,
				new BigDecimal("3.3"), new BigDecimal("3.6"),
				new IncomeAssessment(IncomeStatus.CALCULATED, 2026, 2, IncomeScale.TEN_BRACKETS, "4"),
				null, 1200L, LocalDate.parse("2004-06-01"),
				new Residence(ResidenceStatus.REGISTERED, "41", "41130"), null, null, 7, TIME);
	}
}
