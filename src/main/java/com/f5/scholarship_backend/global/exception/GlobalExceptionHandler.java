package com.f5.scholarship_backend.global.exception;

import java.net.URI;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import com.f5.scholarship_backend.global.config.RequestIdFilter;
import com.f5.scholarship_backend.global.logging.StructuredLogWriter;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.MediaType;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.context.request.ServletWebRequest;
import org.springframework.web.context.request.WebRequest;
import org.springframework.web.servlet.mvc.method.annotation.ResponseEntityExceptionHandler;

@RestControllerAdvice
public class GlobalExceptionHandler extends ResponseEntityExceptionHandler {
	private final StructuredLogWriter logWriter;

	public GlobalExceptionHandler(StructuredLogWriter logWriter) {
		this.logWriter = logWriter;
	}

	/** 업무 오류의 상태와 안전한 안내 문구를 Problem Details 응답으로 변환한다. */
	@ExceptionHandler(BusinessException.class)
	public ResponseEntity<Object> handleBusinessException(BusinessException exception, WebRequest request) {
		ErrorCode code = exception.getErrorCode();
		HttpHeaders headers = new HttpHeaders();
		if (code == ErrorCode.TOKEN_INVALID) {
			headers.set(HttpHeaders.WWW_AUTHENTICATE, "Bearer");
		}
		return problem(code.getStatus(), code.name(), code.getMessage(), List.of(), headers, request,
				code.getStatus().is5xxServerError() ? exception : null);
	}

	/** 내부 오류의 안전한 진단 정보를 기록하고 상세 내용을 숨긴 500 응답을 반환한다. */
	@ExceptionHandler(Exception.class)
	public ResponseEntity<Object> handleUnexpectedException(Exception exception, WebRequest request) {
		ErrorCode code = ErrorCode.INTERNAL_SERVER_ERROR;
		return problem(code.getStatus(), code.name(), code.getMessage(), List.of(),
				new HttpHeaders(), request, exception);
	}

	/** Spring MVC 오류의 HTTP 상태와 헤더를 보존하여 공통 오류 형식으로 변환한다. */
	@Override
	protected ResponseEntity<Object> handleExceptionInternal(Exception exception, Object body,
			HttpHeaders headers, HttpStatusCode status, WebRequest request) {
		if (request instanceof ServletWebRequest servletRequest
				&& servletRequest.getResponse() != null && servletRequest.getResponse().isCommitted()) {
			return null;
		}
		List<FieldErrorResponse> errors = List.of();
		if (exception instanceof MethodArgumentNotValidException validationException) {
			errors = validationException.getBindingResult().getFieldErrors().stream()
					.map(error -> new FieldErrorResponse(error.getField(), "입력값을 확인해 주세요."))
					.distinct().toList();
		}
		ErrorCode code = switch (status.value()) {
			case 400 -> ErrorCode.VALIDATION_ERROR;
			case 404 -> ErrorCode.RESOURCE_NOT_FOUND;
			case 503 -> ErrorCode.SERVICE_UNAVAILABLE;
			default -> null;
		};
		// 명세에 없는 HTTP 오류도 원래 상태와 Allow 등의 헤더를 보존한다.
		HttpStatus httpStatus = HttpStatus.resolve(status.value());
		String codeName = code != null ? code.name()
				: (httpStatus != null ? httpStatus.name() : "HTTP_ERROR");
		String detail = code != null ? code.getMessage()
				: (status.is5xxServerError() ? "서버에서 오류가 발생했습니다." : "요청 방식이나 형식을 확인해 주세요.");
		return problem(status, codeName, detail, errors, headers, request,
				status.is5xxServerError() ? exception : null);
	}

	/** 표준 필드와 오류 코드·필드 오류·요청 ID를 포함한 캐시 금지 오류 응답을 생성한다. */
	private ResponseEntity<Object> problem(HttpStatusCode status, String code, String detail,
			List<FieldErrorResponse> errors, HttpHeaders originalHeaders, WebRequest request, Exception exception) {
		ProblemDetail problem = ProblemDetail.forStatusAndDetail(status, detail);
		problem.setType(URI.create("about:blank"));
		problem.setInstance(URI.create("urn:uuid:" + UUID.randomUUID()));
		problem.setProperty("code", code);
		problem.setProperty("errors", errors);
		problem.setProperty("requestId", requestId(request));
		Map<String, Object> context = new LinkedHashMap<>();
		context.put("problemInstance", problem.getInstance().toString());
		if (!errors.isEmpty()) {
			context.put("validationFields", errors.stream().map(FieldErrorResponse::field).distinct().toList());
		}
		HttpServletRequest servletRequest = ((ServletWebRequest) request).getRequest();
		boolean expectedProfileMissing = status.value() == 404
				&& "GET".equals(servletRequest.getMethod())
				&& "/api/v1/users/me/student-profile".equals(StructuredLogWriter.route(servletRequest));
		boolean expectedAnalysisPolling = status.value() == 409 && "ANALYSIS_NOT_COMPLETED".equals(code);
		boolean expectedNormalFlow = expectedProfileMissing || expectedAnalysisPolling;
		String message = expectedProfileMissing ? "등록된 학생 프로필이 없어 요청한 정보를 찾을 수 없음"
				: expectedAnalysisPolling ? "분석 작업이 진행 중이어서 결과 조회를 기다리는 중"
				: status.is5xxServerError() ? "서버 요청 처리 실패" : "HTTP 요청 처리 실패: " + code;
		logWriter.logHttpFailure(servletRequest, status.value(), code, message, context, exception,
				expectedNormalFlow);
		HttpHeaders headers = new HttpHeaders();
		headers.putAll(originalHeaders);
		headers.setContentType(MediaType.APPLICATION_PROBLEM_JSON);
		headers.setCacheControl("no-store");
		return new ResponseEntity<>(problem, headers, status);
	}

	/** Spring MVC Servlet 요청에 부여된 서버 생성 추적 ID를 조회한다. */
	private String requestId(WebRequest request) {
		return RequestIdFilter.getRequestId(((ServletWebRequest) request).getRequest());
	}
}