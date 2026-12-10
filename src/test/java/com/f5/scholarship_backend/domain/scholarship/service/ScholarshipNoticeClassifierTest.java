package com.f5.scholarship_backend.domain.scholarship.service;

import com.f5.scholarship_backend.domain.scholarship.entity.ScholarshipNoticeType;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;

import java.util.stream.Stream;
import org.junit.jupiter.params.provider.Arguments;

import static com.f5.scholarship_backend.domain.scholarship.entity.ScholarshipNoticeType.*;
import static org.assertj.core.api.Assertions.assertThat;

class ScholarshipNoticeClassifierTest {
	private final ScholarshipNoticeClassifier classifier = new ScholarshipNoticeClassifier();

	@ParameterizedTest
	@MethodSource("notices")
	void classifiesByThePurposeOfTheRelevantSection(String title, String body, ScholarshipNoticeType expected) {
		assertThat(classifier.classify(title, body).type()).isEqualTo(expected);
	}

	static Stream<Arguments> notices() {
		return Stream.of(
				Arguments.of("[공통] RE: 효림장학재단 장학생 추가 선발 안내",
						"<p>장학생 선발 결과를 아래와 같이 안내합니다.</p><h3>선발자 제출 서류</h3>"
								+ "<p>신청방법: 첨부 확인서를 이메일로 제출</p>", RESULT),
				Arguments.of("추가모집 선발명단 및 유의사항 안내",
						"<p>장학생 선발명단을 아래와 같이 공지합니다.</p><p>합격자만 서류를 제출해 주세요.</p>", RESULT),
				Arguments.of("[글로벌] 동계방학 집중근로 희망근로지 신청 안내",
						"<p>1. 신청기간: 12.1~12.2</p><p>2. 신청방법: 붙임1 참조</p>"
								+ "<p>3. 신청대상: 2학기 국가근로장학금을 신청한 재학생</p>"
								+ "<p>4. 근로장학생 선발 결과 공개: 다음 주 공개 예정</p>", RECRUITMENT),
				Arguments.of("푸른등대 신규장학생 선발",
						"<table><tr><th>신청기간</th><td>12월 1일~12월 10일</td></tr>"
								+ "<tr><th>신청방법</th><td>한국장학재단 홈페이지</td></tr></table>", RECRUITMENT),
				Arguments.of("장학생 선발 결과와 추가 모집",
						"<p>장학생 선발 결과를 아래와 같이 공지합니다.</p><h3>장학생 추가 모집</h3>"
								+ "<p>지원대상: 모든 재학생</p><p>지원방법: 학교 포털</p>", RECRUITMENT),
				Arguments.of("장학생 선발 결과 및 추가 모집",
						"장학생 선발 결과를 안내합니다.\n추가 모집\n신청기간: 12월 1일~12월 10일", REVIEW_PENDING),
				Arguments.of("장학생 선발 예정 안내",
						"<h3>추후 일정</h3><p>장학생 선발 결과 공개 예정입니다.</p>", REVIEW_PENDING),
				Arguments.of("장학생 선발 일정",
						"<p>장학생 선발 결과 공개: 12월 20일</p>", REVIEW_PENDING),
				Arguments.of("장학생 지원 안내", "<p>신청기간: 12월 1일~12월 10일</p>", REVIEW_PENDING),
				Arguments.of("계속근로 여부 조사", "<p>계속근로 여부를 조사합니다.</p><p>신청방법: 첨부 제출</p>",
						OTHER),
				Arguments.of("장학금 수혜 내역 확인 방법 안내", "<p>장학금 수혜 내역 확인 절차를 안내합니다.</p>", OTHER),
				Arguments.of("계절학기 성적 포함 신청", "<p>기존 신청자 중 성적 합산이 필요한 경우에만 해당합니다.</p>"
						+ "<p>신청방법: 담당자 이메일</p>", OTHER),
				Arguments.of("교내 공모전 공고", "<p>공모전 개최를 안내합니다.</p><p>신청방법: 학교 포털</p>", OTHER),
				Arguments.of("장학생 선발 결과와 추가 모집",
						"<p>장학생 선발 결과를 안내합니다. 추가 모집을 시작합니다.</p>"
								+ "<p>지원대상: 모든 재학생</p><p>지원방법: 학교 포털</p>", RECRUITMENT),
				Arguments.of("장학생 선발 결과",
						"<p>장학생 선발 결과를 공지하며, 오리엔테이션은 추후 진행할 예정입니다.</p>", RESULT),
				Arguments.of("장학생 선발 결과",
						"<p>장학생 선발 결과는 추후 발표할 예정입니다. 제출 자료는 아래에서 확인합니다.</p>",
						REVIEW_PENDING),
				Arguments.of("장학금 지급 안내",
						"<p>신청대상: 재학생</p><p>신청방법: 학교 포털에서 제출</p>", OTHER),
				Arguments.of("장학금 지급 안내", "<p>자세한 내용은 첨부를 확인하세요.</p>", OTHER),
				Arguments.of("장학생 선발 결과와 추가 모집",
						"<p>장학생 선발 결과를 안내합니다. 선발자 등록 문의는 아래를 참고하세요.</p>"
								+ "<p>신청대상: 선발된 학생</p><p>신청방법: 학교 포털</p>", RESULT),
				Arguments.of("동계방학 중 '계속근로' 여부 조사 안내",
						"<p>□ 계속근로 여부 조사</p><p>기타 세부사항은 '국가근로장학생 선발 결과 및 유의사항 안내' 참고 ☞ [링크]</p>", OTHER),
				Arguments.of("국가근로장학생 추가 선발(2차) 결과 및 유의사항 안내",
						"<p>국가근로장학생 추가 선발(2차) 결과를 다음과 같이 안내합니다.</p>"
								+ "<p>선발되신 학생은 참여 확인서를 제출하세요.</p>", RESULT),
				Arguments.of("국가우수(이공계) 일시지원유형 선발(선발후수정)",
						"<p>□ 장 학 명: 국가우수(이공계) 일시지원유형</p><p>□ 선발대상: 이공계열 재학생</p>"
								+ "<p>□ 신청기간: 2026.11.13~11.23</p><p>□ 신청방법: 장학복지팀 방문 제출</p>"
								+ "<p>[선발자 안내사항]</p><p>□ 제출기한: 2026.12.03까지</p>", RECRUITMENT),
				Arguments.of("국가근로장학금 1차 학생 신청기간 안내",
						"<p>- 신청기간: 2026.11.24~2027.1.7</p><p>- 신청방법: 한국장학재단 홈페이지에서 신청</p>", RECRUITMENT),
				Arguments.of("장학생 선발 계획 안내",
						"<p>1. 신청자격: 경주시 거주자</p><p>4. 온라인접수: 2026.09.07~09.23</p>", RECRUITMENT),
				Arguments.of("교외 장학생 추가 선발 안내",
						"<p>1. 신청자격: 재학생</p><p>5. 신청 기한 및 방법: 2026.10.6까지 장학복지팀에 방문 제출</p>", RECRUITMENT),
				Arguments.of("교외 장학생 선발 안내",
						"<p>1. 선발대상: 재학생</p><p>2. 제출서류: 첨부참조</p><p>4. 신청기한: 2026.12.28~2027.1.4</p>",
						REVIEW_PENDING),
				Arguments.of("신입생, 편입생 장학금 신청 안내",
						"<p>신청방법: 한국장학재단 홈페이지 신청</p>"
								+ "<p>신청기간: 1학기(5월), 2학기(11월)에 각각 신청 가능</p>", OTHER),
				Arguments.of("장학 공고",
						"<p>장학생 선발 결과를 발표합니다(첨부 안내 참고).</p>", RESULT),
				Arguments.of("장학 공고",
						"<p>장학생 선발 결과는 붙임 명단에서 확인할 수 있습니다(첨부 안내 참고).</p>", RESULT),
				Arguments.of("장학생 선발 결과",
						"<p>장학생 선발 결과는 이전 공고를 확인해 주세요.</p>", REVIEW_PENDING),
				Arguments.of("장학 공고",
						"<p>장학생 선발 결과 발표 예정입니다(첨부 안내 참고).</p>", REVIEW_PENDING),
				Arguments.of("장학생 선발 결과", null, REVIEW_PENDING));
	}
}
