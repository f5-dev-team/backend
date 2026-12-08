package com.f5.scholarship_backend.domain.analysis.controller;

import java.security.Principal;
import com.f5.scholarship_backend.domain.analysis.controller.docs.AnalysisControllerDocs;
import com.f5.scholarship_backend.domain.analysis.dto.AnalysisCreateRequest;
import com.f5.scholarship_backend.domain.analysis.dto.AnalysisCreateResponse;
import com.f5.scholarship_backend.domain.analysis.dto.AnalysisEvidenceResponse;
import com.f5.scholarship_backend.domain.analysis.dto.AnalysisRecommendationsResponse;
import com.f5.scholarship_backend.domain.analysis.dto.AnalysisStatusResponse;
import com.f5.scholarship_backend.domain.analysis.dto.AnalysisTopRecommendationsResponse;
import com.f5.scholarship_backend.domain.analysis.enums.RecommendationSort;
import com.f5.scholarship_backend.domain.analysis.service.AnalysisService;
import com.f5.scholarship_backend.domain.matching.enums.EligibilityStatus;
import com.f5.scholarship_backend.global.config.RequestIdFilter;
import com.f5.scholarship_backend.global.exception.BusinessException;
import com.f5.scholarship_backend.global.exception.ErrorCode;
import com.f5.scholarship_backend.global.response.ApiResponse;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.util.UriComponentsBuilder;

@RestController
@RequestMapping("/api/v1/analyses")
public class AnalysisController implements AnalysisControllerDocs {
	private final AnalysisService analysisService;

	/** 분석 접수 Service를 주입한다. */
	public AnalysisController(AnalysisService analysisService) {
		this.analysisService = analysisService;
	}

	/** 본인 프로필 버전으로 분석을 접수하고 202 응답과 상태 조회 주소를 구성한다. */
	@Override
	@PostMapping
	public ResponseEntity<ApiResponse<AnalysisCreateResponse>> createAnalysis(
			@Valid @RequestBody AnalysisCreateRequest request,
			Principal principal, HttpServletRequest servletRequest) {
		String userId = requireUserId(principal);
		if (!servletRequest.getParameterMap().isEmpty()) {
			throw new BusinessException(ErrorCode.VALIDATION_ERROR);
		}
		var result = analysisService.create(userId, request.profileVersion());
		var location = UriComponentsBuilder.fromPath("/api/v1/analyses")
				.pathSegment(result.analysisId()).build().encode().toUri();
		return ResponseEntity.accepted().location(location).cacheControl(CacheControl.noStore())
				.body(ApiResponse.of(result, RequestIdFilter.getRequestId(servletRequest)));
	}

	@Override
	@GetMapping("/{analysisId}")
	public ResponseEntity<ApiResponse<AnalysisStatusResponse>> getAnalysisStatus(
			@PathVariable String analysisId, Principal principal, HttpServletRequest servletRequest) {
		var result = analysisService.findStatus(requireUserId(principal), analysisId);
		return ResponseEntity.ok().cacheControl(CacheControl.noStore())
				.body(ApiResponse.of(result, RequestIdFilter.getRequestId(servletRequest)));
	}

	@Override
	@GetMapping("/{analysisId}/recommendations")
	public ResponseEntity<ApiResponse<AnalysisRecommendationsResponse>> getRecommendations(
			@PathVariable String analysisId,
			@RequestParam(defaultValue = "0") int page,
			@RequestParam(defaultValue = "20") int size,
			@RequestParam(required = false) EligibilityStatus eligibilityStatus,
			@RequestParam(defaultValue = "LATEST") RecommendationSort sort,
			Principal principal, HttpServletRequest servletRequest) {
		var result = analysisService.findRecommendations(requireUserId(principal), analysisId, page, size,
				eligibilityStatus, sort);

		return ResponseEntity.ok().cacheControl(CacheControl.noStore())
				.body(ApiResponse.of(result, RequestIdFilter.getRequestId(servletRequest)));
	}

	@Override
	@GetMapping("/{analysisId}/recommendations/top")
	public ResponseEntity<ApiResponse<AnalysisTopRecommendationsResponse>> getTopRecommendations(
			@PathVariable String analysisId, Principal principal, HttpServletRequest servletRequest) {
		var result = analysisService.findTopRecommendations(requireUserId(principal), analysisId);
		return ResponseEntity.ok().cacheControl(CacheControl.noStore())
				.body(ApiResponse.of(result, RequestIdFilter.getRequestId(servletRequest)));
	}

	@Override
	@GetMapping("/{analysisId}/recommendations/{scholarshipId}/evidence")
	public ResponseEntity<ApiResponse<AnalysisEvidenceResponse>> getRecommendationEvidence(
			@PathVariable String analysisId, @PathVariable String scholarshipId,
			Principal principal, HttpServletRequest servletRequest) {
		var result = analysisService.findEvidence(requireUserId(principal), analysisId, scholarshipId);
		return ResponseEntity.ok().cacheControl(CacheControl.noStore())
				.body(ApiResponse.of(result, RequestIdFilter.getRequestId(servletRequest)));
	}

	private static String requireUserId(Principal principal) {
		if (principal == null || principal.getName() == null || principal.getName().isBlank()) {
			throw new BusinessException(ErrorCode.TOKEN_INVALID);
		}
		return principal.getName();
	}
}
