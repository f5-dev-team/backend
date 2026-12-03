package com.f5.scholarship_backend.domain.notification;

import java.sql.Timestamp;
import java.time.Instant;
import com.f5.scholarship_backend.domain.user.enums.UserRole;
import com.f5.scholarship_backend.global.security.JwtTokenProvider;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import static org.hamcrest.Matchers.nullValue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest(properties = "spring.datasource.url=jdbc:h2:mem:notificationTest")
@AutoConfigureMockMvc
@ActiveProfiles("test")
class NotificationApiIntegrationTest {
	private static final String PATH = "/api/v1/users/me/notifications";
	private static final Instant CREATED = Instant.parse("2026-11-20T09:00:00Z");

	@Autowired private MockMvc mvc;
	@Autowired private JwtTokenProvider tokens;
	@Autowired private JdbcTemplate jdbc;

	@AfterEach
	void clearFixtures() {
		jdbc.update("delete from notifications");
	}

	@Test
	void filtersByTokenOwnerAndPaginatesWithStableOrdering() throws Exception {
		insert(1, 20, 100, "NEW_SCHOLARSHIP", null, CREATED);
		insert(2, 20, 101, "DEADLINE_APPROACHING", null, CREATED.plusSeconds(1));
		insert(3, 20, 102, "ELIGIBLE_SCHOLARSHIP", 50L, CREATED.plusSeconds(1));
		insert(4, 21, 103, "NEW_SCHOLARSHIP", null, CREATED.plusSeconds(2));

		String owner = token("20", UserRole.USER);
		mvc.perform(get(PATH).header("Authorization", owner).param("size", "2").param("userId", "21"))
				.andExpect(status().isOk())
				.andExpect(header().string("Cache-Control", "no-store"))
				.andExpect(jsonPath("$.meta.requestId").isString())
				.andExpect(jsonPath("$.data.totalElements").value(3))
				.andExpect(jsonPath("$.data.totalPages").value(2))
				.andExpect(jsonPath("$.data.page").value(0))
				.andExpect(jsonPath("$.data.size").value(2))
				.andExpect(jsonPath("$.data.items[0].notificationId").value("3"))
				.andExpect(jsonPath("$.data.items[0].type").value("ELIGIBLE_SCHOLARSHIP"))
				.andExpect(jsonPath("$.data.items[0].message").value("테스트 알림 3"))
				.andExpect(jsonPath("$.data.items[0].scholarshipId").value("102"))
				.andExpect(jsonPath("$.data.items[0].analysisId").value("50"))
				.andExpect(jsonPath("$.data.items[0].createdAt").value(CREATED.plusSeconds(1).toString()))
				.andExpect(jsonPath("$.data.items[1].notificationId").value("2"))
				.andExpect(jsonPath("$.data.items[1].analysisId").value(nullValue()))
				.andExpect(jsonPath("$.data.items[0].eventKey").doesNotExist())
				.andExpect(jsonPath("$.data.items[0].userId").doesNotExist());
		mvc.perform(get(PATH).header("Authorization", owner).param("page", "1").param("size", "2"))
				.andExpect(status().isOk()).andExpect(jsonPath("$.data.items[0].notificationId").value("1"));
		mvc.perform(get(PATH).header("Authorization", owner).param("page", Integer.toString(Integer.MAX_VALUE)))
				.andExpect(status().isOk()).andExpect(jsonPath("$.data.items").isEmpty())
				.andExpect(jsonPath("$.data.totalElements").value(3));
		mvc.perform(get(PATH).header("Authorization", token("21", UserRole.USER)))
				.andExpect(status().isOk()).andExpect(jsonPath("$.data.items.length()").value(1))
				.andExpect(jsonPath("$.data.items[0].notificationId").value("4"));
	}

	@Test
	void enforcesStudentAccessAndValidatesPaging() throws Exception {
		mvc.perform(get(PATH)).andExpect(status().isUnauthorized());
		mvc.perform(get(PATH).header("Authorization", token("20", UserRole.ADMIN))).andExpect(status().isForbidden());
		mvc.perform(get(PATH).header("Authorization", token("bad-id", UserRole.USER))).andExpect(status().isUnauthorized());
		String student = token("20", UserRole.USER);
		mvc.perform(get(PATH).header("Authorization", student)).andExpect(status().isOk())
				.andExpect(jsonPath("$.data.items").isEmpty()).andExpect(jsonPath("$.data.size").value(20))
				.andExpect(jsonPath("$.data.totalPages").value(0));
		mvc.perform(get(PATH).header("Authorization", student).param("page", "-1")).andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.code").value("VALIDATION_ERROR"));
		mvc.perform(get(PATH).header("Authorization", student).param("size", "101")).andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.code").value("VALIDATION_ERROR"));
	}

	private void insert(long id, long user, long scholarship, String type, Long analysis, Instant created) {
		jdbc.update("""
				insert into notifications (notification_id, user_id, scholarship_id, analysis_id, type, message, event_key, created_at)
				values (?, ?, ?, ?, ?, ?, ?, ?)
				""", id, user, scholarship, analysis, type, "테스트 알림 " + id, "test:" + id, Timestamp.from(created));
	}

	private String token(String id, UserRole role) {
		return "Bearer " + tokens.createAccessToken(id, role);
	}
}
