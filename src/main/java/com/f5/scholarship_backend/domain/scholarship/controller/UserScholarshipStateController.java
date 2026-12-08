package com.f5.scholarship_backend.domain.scholarship.controller;

import java.security.Principal;
import com.f5.scholarship_backend.domain.scholarship.controller.docs.UserScholarshipStateControllerDocs;
import com.f5.scholarship_backend.domain.scholarship.dto.UserBookmarkListResponse;
import com.f5.scholarship_backend.domain.scholarship.dto.UserHiddenScholarshipListResponse;
import com.f5.scholarship_backend.domain.scholarship.dto.UserScholarshipStateUpsertResponse;
import com.f5.scholarship_backend.domain.scholarship.service.UserScholarshipStateService;
import com.f5.scholarship_backend.global.config.RequestIdFilter;
import com.f5.scholarship_backend.global.exception.BusinessException;
import com.f5.scholarship_backend.global.exception.ErrorCode;
import com.f5.scholarship_backend.global.response.ApiResponse;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/users/me")
public class UserScholarshipStateController implements UserScholarshipStateControllerDocs {
	private final UserScholarshipStateService states;

	public UserScholarshipStateController(UserScholarshipStateService states) {
		this.states = states;
	}

	@Override
	@GetMapping("/bookmarks")
	public ResponseEntity<ApiResponse<UserBookmarkListResponse>> getMyBookmarks(
			@RequestParam(defaultValue = "0") int page,
			@RequestParam(defaultValue = "20") int size,
			Principal principal,
			HttpServletRequest request) {
		return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(ApiResponse.of(
				states.findBookmarks(authenticatedUserId(principal), page, size),
				RequestIdFilter.getRequestId(request)));
	}

	@Override
	@PutMapping("/bookmarks/{scholarshipId}")
	public ResponseEntity<ApiResponse<UserScholarshipStateUpsertResponse>> putMyBookmark(
			@PathVariable String scholarshipId,
			Principal principal,
			HttpServletRequest request) {
		return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(ApiResponse.of(
				states.putBookmark(authenticatedUserId(principal), scholarshipId),
				RequestIdFilter.getRequestId(request)));
	}

	@Override
	@DeleteMapping("/bookmarks/{scholarshipId}")
	public ResponseEntity<ApiResponse<Void>> deleteMyBookmark(
			@PathVariable String scholarshipId,
			Principal principal,
			HttpServletRequest request) {
		states.deleteBookmark(authenticatedUserId(principal), scholarshipId);
		return ResponseEntity.ok().cacheControl(CacheControl.noStore())
				.body(ApiResponse.of(null, RequestIdFilter.getRequestId(request)));
	}

	@Override
	@GetMapping("/hidden-scholarships")
	public ResponseEntity<ApiResponse<UserHiddenScholarshipListResponse>> getMyHiddenScholarships(
			@RequestParam(defaultValue = "0") int page,
			@RequestParam(defaultValue = "20") int size,
			Principal principal,
			HttpServletRequest request) {
		return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(ApiResponse.of(
				states.findHiddenScholarships(authenticatedUserId(principal), page, size),
				RequestIdFilter.getRequestId(request)));
	}

	@Override
	@PutMapping("/hidden-scholarships/{scholarshipId}")
	public ResponseEntity<ApiResponse<UserScholarshipStateUpsertResponse>> putMyHiddenScholarship(
			@PathVariable String scholarshipId,
			Principal principal,
			HttpServletRequest request) {
		return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(ApiResponse.of(
				states.putHiddenScholarship(authenticatedUserId(principal), scholarshipId),
				RequestIdFilter.getRequestId(request)));
	}

	@Override
	@DeleteMapping("/hidden-scholarships/{scholarshipId}")
	public ResponseEntity<ApiResponse<Void>> deleteMyHiddenScholarship(
			@PathVariable String scholarshipId,
			Principal principal,
			HttpServletRequest request) {
		states.deleteHiddenScholarship(authenticatedUserId(principal), scholarshipId);
		return ResponseEntity.ok().cacheControl(CacheControl.noStore())
				.body(ApiResponse.of(null, RequestIdFilter.getRequestId(request)));
	}

	private long authenticatedUserId(Principal principal) {
		if (principal == null || principal.getName() == null || principal.getName().isBlank()) {
			throw new BusinessException(ErrorCode.TOKEN_INVALID);
		}
		try {
			long userId = Long.parseLong(principal.getName());
			if (userId > 0) {
				return userId;
			}
		} catch (NumberFormatException invalidPrincipal) {
			throw new BusinessException(ErrorCode.TOKEN_INVALID);
		}
		throw new BusinessException(ErrorCode.TOKEN_INVALID);
	}
}

