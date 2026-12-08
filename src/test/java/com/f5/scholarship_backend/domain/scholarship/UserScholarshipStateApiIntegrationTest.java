package com.f5.scholarship_backend.domain.scholarship;

import java.sql.Timestamp;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import com.f5.scholarship_backend.domain.scholarship.entity.Scholarship;
import com.f5.scholarship_backend.domain.scholarship.entity.ScholarshipVersion;
import com.f5.scholarship_backend.domain.scholarship.entity.UserScholarshipStateEntity;
import com.f5.scholarship_backend.domain.scholarship.enums.UserScholarshipState;
import com.f5.scholarship_backend.domain.scholarship.repository.ScholarshipRepository;
import com.f5.scholarship_backend.domain.scholarship.repository.ScholarshipVersionRepository;
import com.f5.scholarship_backend.domain.scholarship.repository.UserScholarshipStateRepository;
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
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.endsWith;
import static org.hamcrest.Matchers.nullValue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest(properties = "spring.datasource.url=jdbc:h2:mem:userScholarshipStateTest")
@AutoConfigureMockMvc
@ActiveProfiles("test")
class UserScholarshipStateApiIntegrationTest {
	private static final String BOOKMARKS_URL = "/api/v1/users/me/bookmarks";
	private static final String HIDDEN_URL = "/api/v1/users/me/hidden-scholarships";
	private static final ZoneId KOREA = ZoneId.of("Asia/Seoul");
	private static final Instant FIXTURE_NOW = Instant.parse("2026-12-08T00:00:00Z");

	@Autowired private MockMvc mvc;
	@Autowired private JwtTokenProvider tokens;
	@Autowired private JdbcTemplate jdbc;
	@Autowired private UserRepository users;
	@Autowired private ScholarshipRepository scholarships;
	@Autowired private ScholarshipVersionRepository versions;
	@Autowired private UserScholarshipStateRepository states;

	@AfterEach
	void cleanFixtures() {
		for (String table : List.of("user_scholarship_states", "scholarship_conditions", "version_documents",
				"scholarship_documents", "scholarship_versions", "scholarship_crawl_state", "scholarships", "users")) {
			jdbc.update("delete from " + table);
		}
	}

	@Test
	void managesBookmarksWithIdempotencyPaginationAndDeleteContract() throws Exception {
		User user = createUser("bookmark");
		String authorization = bearer(user.getId());

		Instant endAtForDday = LocalDate.now(KOREA).plusDays(3).atStartOfDay(KOREA).toInstant();
		long first = createScholarshipWithLatestVersion("bookmark-first", "초기 제목", "최신 제목",
				LocalDate.of(2026, 12, 1), FIXTURE_NOW.minus(2, ChronoUnit.DAYS),
				endAtForDday, "2026-12-01 ~ 2026-12-11");
		long second = createScholarship("bookmark-second", "두번째 공고", null,
				FIXTURE_NOW.minus(1, ChronoUnit.DAYS), null, null);
		long third = createScholarship("bookmark-third", "세번째 공고", LocalDate.of(2026, 12, 2),
				FIXTURE_NOW.minus(3, ChronoUnit.DAYS), endAtForDday.plus(5, ChronoUnit.DAYS), "상시");

		mvc.perform(put(BOOKMARKS_URL + "/" + first).header("Authorization", authorization))
				.andExpect(status().isOk())
				.andExpect(header().string("Cache-Control", "no-store"))
				.andExpect(jsonPath("$.data.state").value("BOOKMARKED"))
				.andExpect(jsonPath("$.data.scholarshipId").value(Long.toString(first)))
				.andExpect(jsonPath("$.data.updatedAt", endsWith("Z")));
		mvc.perform(put(BOOKMARKS_URL + "/" + first).header("Authorization", authorization))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.data.state").value("BOOKMARKED"));
		mvc.perform(put(BOOKMARKS_URL + "/" + second).header("Authorization", authorization))
				.andExpect(status().isOk());
		mvc.perform(put(BOOKMARKS_URL + "/" + third).header("Authorization", authorization))
				.andExpect(status().isOk());

		Instant tie = Instant.parse("2026-12-07T10:00:00Z");
		setStateTime(user.getId(), second, tie);
		setStateTime(user.getId(), third, tie);
		setStateTime(user.getId(), first, Instant.parse("2026-12-06T10:00:00Z"));

		long expectedDday = ChronoUnit.DAYS.between(LocalDate.now(KOREA),
				endAtForDday.plus(5, ChronoUnit.DAYS).atZone(KOREA).toLocalDate());
		mvc.perform(get(BOOKMARKS_URL).header("Authorization", authorization)
						.param("page", "0").param("size", "2"))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.data.page").value(0))
				.andExpect(jsonPath("$.data.size").value(2))
				.andExpect(jsonPath("$.data.totalElements").value(3))
				.andExpect(jsonPath("$.data.totalPages").value(2))
				.andExpect(jsonPath("$.data.items[0].scholarshipId").value(Long.toString(third)))
				.andExpect(jsonPath("$.data.items[1].scholarshipId").value(Long.toString(second)))
				.andExpect(jsonPath("$.data.items[0].publishedDate").value("2026-12-02"))
				.andExpect(jsonPath("$.data.items[1].publishedDate").value(nullValue()))
				.andExpect(jsonPath("$.data.items[0].dDay").value(expectedDday))
				.andExpect(jsonPath("$.data.items[1].dDay").value(nullValue()))
				.andExpect(jsonPath("$.data.items[1].applicationEndAt").value(nullValue()))
				.andExpect(jsonPath("$.data.items[0].bookmarkedAt", endsWith("Z")));

		mvc.perform(get(BOOKMARKS_URL).header("Authorization", authorization)
						.param("page", "1").param("size", "2"))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.data.items[0].scholarshipId").value(Long.toString(first)))
				.andExpect(jsonPath("$.data.items[0].title").value("최신 제목"))
				.andExpect(jsonPath("$.data.items[0].publishedDate").value("2026-12-01"));

		mvc.perform(delete(BOOKMARKS_URL + "/" + second).header("Authorization", authorization))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.data").value(nullValue()));
		mvc.perform(delete(BOOKMARKS_URL + "/" + second).header("Authorization", authorization))
				.andExpect(status().isNotFound())
				.andExpect(jsonPath("$.code").value("RESOURCE_NOT_FOUND"));
		mvc.perform(delete(BOOKMARKS_URL + "/99999999").header("Authorization", authorization))
				.andExpect(status().isNotFound())
				.andExpect(jsonPath("$.code").value("RESOURCE_NOT_FOUND"));
	}

	@Test
	void managesHiddenScholarshipsWithIdempotencyPaginationAndDeleteContract() throws Exception {
		User user = createUser("hidden");
		String authorization = bearer(user.getId());
		long first = createScholarship("hidden-first", "숨김 공고 A", LocalDate.of(2026, 12, 3),
				FIXTURE_NOW, FIXTURE_NOW.plus(1, ChronoUnit.DAYS), "하루");
		long second = createScholarship("hidden-second", "숨김 공고 B", LocalDate.of(2026, 12, 4),
				FIXTURE_NOW.plus(10, ChronoUnit.MINUTES), FIXTURE_NOW.plus(2, ChronoUnit.DAYS), "이틀");

		mvc.perform(put(HIDDEN_URL + "/" + first).header("Authorization", authorization))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.data.state").value("HIDDEN"));
		mvc.perform(put(HIDDEN_URL + "/" + first).header("Authorization", authorization))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.data.state").value("HIDDEN"));
		mvc.perform(put(HIDDEN_URL + "/" + second).header("Authorization", authorization))
				.andExpect(status().isOk());
		setStateTime(user.getId(), first, Instant.parse("2026-12-06T10:00:00Z"));
		setStateTime(user.getId(), second, Instant.parse("2026-12-07T10:00:00Z"));

		mvc.perform(get(HIDDEN_URL).header("Authorization", authorization)
						.param("page", "0").param("size", "20"))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.data.totalElements").value(2))
				.andExpect(jsonPath("$.data.items[0].scholarshipId").value(Long.toString(second)))
				.andExpect(jsonPath("$.data.items[1].scholarshipId").value(Long.toString(first)))
				.andExpect(jsonPath("$.data.items[0].hiddenAt", endsWith("Z")));

		mvc.perform(delete(HIDDEN_URL + "/" + second).header("Authorization", authorization))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.data").value(nullValue()));
		mvc.perform(delete(HIDDEN_URL + "/" + second).header("Authorization", authorization))
				.andExpect(status().isNotFound())
				.andExpect(jsonPath("$.code").value("RESOURCE_NOT_FOUND"));

		long bookmarked = createScholarship("hidden-opposite", "반대 상태 공고", LocalDate.of(2026, 12, 5),
				FIXTURE_NOW, FIXTURE_NOW.plus(3, ChronoUnit.DAYS), "삼일");
		states.saveAndFlush(new UserScholarshipStateEntity(user.getId(), bookmarked,
				UserScholarshipState.BOOKMARKED, FIXTURE_NOW));
		mvc.perform(delete(HIDDEN_URL + "/" + bookmarked).header("Authorization", authorization))
				.andExpect(status().isNotFound())
				.andExpect(jsonPath("$.code").value("RESOURCE_NOT_FOUND"));
	}

	@Test
	void rejectsMutuallyExclusiveStateRequestsWithRfc9457ProblemDetails() throws Exception {
		User user = createUser("conflict");
		String authorization = bearer(user.getId());
		long bookmarked = createScholarship("conflict-bookmark", "충돌 북마크", LocalDate.of(2026, 11, 1),
				FIXTURE_NOW, FIXTURE_NOW.plus(1, ChronoUnit.DAYS), "기간");
		long hidden = createScholarship("conflict-hidden", "충돌 숨김", LocalDate.of(2026, 11, 2),
				FIXTURE_NOW, FIXTURE_NOW.plus(2, ChronoUnit.DAYS), "기간");

		mvc.perform(put(BOOKMARKS_URL + "/" + bookmarked).header("Authorization", authorization))
				.andExpect(status().isOk());
		MvcResult hiddenConflict = mvc.perform(put(HIDDEN_URL + "/" + bookmarked)
						.header("Authorization", authorization))
				.andExpect(status().isConflict())
				.andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
				.andExpect(jsonPath("$.code").value("SCHOLARSHIP_STATE_CONFLICT"))
				.andReturn();
		assertThat(JsonPath.<String>read(hiddenConflict.getResponse().getContentAsString(), "$.requestId"))
				.isEqualTo(hiddenConflict.getResponse().getHeader("X-Request-Id"));

		mvc.perform(put(HIDDEN_URL + "/" + hidden).header("Authorization", authorization))
				.andExpect(status().isOk());
		mvc.perform(put(BOOKMARKS_URL + "/" + hidden).header("Authorization", authorization))
				.andExpect(status().isConflict())
				.andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
				.andExpect(jsonPath("$.code").value("SCHOLARSHIP_STATE_CONFLICT"));
	}

	@Test
	void enforcesOwnershipAuthenticationAndPaginationValidation() throws Exception {
		User owner = createUser("owner");
		User other = createUser("other");
		String ownerAuth = bearer(owner.getId());
		String otherAuth = bearer(other.getId());
		long scholarshipId = createScholarship("ownership", "소유권 공고", LocalDate.of(2026, 12, 1),
				FIXTURE_NOW, FIXTURE_NOW.plus(1, ChronoUnit.DAYS), "기간");
		states.saveAndFlush(new UserScholarshipStateEntity(owner.getId(), scholarshipId,
				UserScholarshipState.BOOKMARKED, FIXTURE_NOW));

		mvc.perform(get(BOOKMARKS_URL).header("Authorization", otherAuth))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.data.items").isEmpty());
		mvc.perform(delete(BOOKMARKS_URL + "/" + scholarshipId).header("Authorization", otherAuth))
				.andExpect(status().isNotFound())
				.andExpect(jsonPath("$.code").value("RESOURCE_NOT_FOUND"));

		mvc.perform(get(BOOKMARKS_URL))
				.andExpect(status().isUnauthorized())
				.andExpect(jsonPath("$.code").value("TOKEN_INVALID"));
		mvc.perform(put(BOOKMARKS_URL + "/99999999").header("Authorization", ownerAuth))
				.andExpect(status().isNotFound())
				.andExpect(jsonPath("$.code").value("RESOURCE_NOT_FOUND"));
		mvc.perform(get(BOOKMARKS_URL).header("Authorization", ownerAuth).param("size", "101"))
				.andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.code").value("VALIDATION_ERROR"));
		mvc.perform(get(BOOKMARKS_URL).header("Authorization", ownerAuth).param("page", "-1"))
				.andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.code").value("VALIDATION_ERROR"));
	}

	@Test
	void handlesConcurrentBookmarkAndHiddenRequestsWithout500AndKeepsSingleRow() throws Exception {
		User user = createUser("concurrent");
		String authorization = bearer(user.getId());
		long scholarshipId = createScholarship("concurrency", "동시성 공고", LocalDate.of(2026, 12, 1),
				FIXTURE_NOW, FIXTURE_NOW.plus(3, ChronoUnit.DAYS), "기간");

		List<MvcResult> results = performAtOnce(
				() -> mvc.perform(put(BOOKMARKS_URL + "/" + scholarshipId)
						.header("Authorization", authorization)).andReturn(),
				() -> mvc.perform(put(HIDDEN_URL + "/" + scholarshipId)
						.header("Authorization", authorization)).andReturn());

		assertThat(results).extracting(result -> result.getResponse().getStatus())
				.containsExactlyInAnyOrder(200, 409);
		assertThat(results).allSatisfy(result ->
				assertThat(result.getResponse().getStatus()).isIn(200, 409));
		Integer count = jdbc.queryForObject("""
				select count(*) from user_scholarship_states
				where user_id = ? and scholarship_id = ?
				""", Integer.class, user.getId(), scholarshipId);
		assertThat(count).isEqualTo(1);
		String state = jdbc.queryForObject("""
				select state from user_scholarship_states
				where user_id = ? and scholarship_id = ?
				""", String.class, user.getId(), scholarshipId);
		assertThat(state).isIn("BOOKMARKED", "HIDDEN");
	}

	private User createUser(String suffix) {
		return users.saveAndFlush(User.create("state." + suffix + "@gachon.ac.kr", "hash",
				UserRole.USER, "사용자-" + suffix, FIXTURE_NOW, false));
	}

	private long createScholarshipWithLatestVersion(String key, String previousTitle, String latestTitle,
			LocalDate publishedDate, Instant startAt, Instant endAt, String periodText) {
		long id = scholarships.saveAndFlush(new Scholarship(key, FIXTURE_NOW)).getId();
		versions.saveAndFlush(new ScholarshipVersion(id, 1, previousTitle,
				"https://example.test/" + key + "/1", "<p>old</p>", "[]", FIXTURE_NOW));
		var latest = new ScholarshipVersion(id, 2, latestTitle, "https://example.test/" + key + "/2",
				"<p>new</p>", "[]", publishedDate, FIXTURE_NOW.plusSeconds(1));
		latest.recordApplicationPeriod(startAt, endAt, periodText);
		versions.saveAndFlush(latest);
		return id;
	}

	private long createScholarship(String key, String title, LocalDate publishedDate,
			Instant startAt, Instant endAt, String periodText) {
		long id = scholarships.saveAndFlush(new Scholarship(key, FIXTURE_NOW)).getId();
		var version = new ScholarshipVersion(id, 1, title, "https://example.test/" + key,
				"<p>body</p>", "[]", publishedDate, FIXTURE_NOW.plusSeconds(1));
		version.recordApplicationPeriod(startAt, endAt, periodText);
		versions.saveAndFlush(version);
		return id;
	}

	private void setStateTime(long userId, long scholarshipId, Instant updatedAt) {
		jdbc.update("""
				update user_scholarship_states
				set created_at = ?, updated_at = ?
				where user_id = ? and scholarship_id = ?
				""", Timestamp.from(updatedAt), Timestamp.from(updatedAt), userId, scholarshipId);
	}

	private List<MvcResult> performAtOnce(java.util.concurrent.Callable<MvcResult> first,
			java.util.concurrent.Callable<MvcResult> second) throws Exception {
		ExecutorService executor = Executors.newFixedThreadPool(2);
		CountDownLatch ready = new CountDownLatch(2);
		CountDownLatch start = new CountDownLatch(1);
		try {
			Future<MvcResult> firstResult = executor.submit(() -> {
				ready.countDown();
				start.await();
				return first.call();
			});
			Future<MvcResult> secondResult = executor.submit(() -> {
				ready.countDown();
				start.await();
				return second.call();
			});
			assertThat(ready.await(10, TimeUnit.SECONDS)).isTrue();
			start.countDown();
			return List.of(firstResult.get(), secondResult.get());
		} finally {
			executor.shutdownNow();
		}
	}

	private String bearer(Long userId) {
		return "Bearer " + tokens.createAccessToken(userId.toString(), UserRole.USER);
	}
}

