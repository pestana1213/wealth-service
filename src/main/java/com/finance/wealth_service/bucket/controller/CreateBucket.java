package com.finance.wealth_service.bucket.controller;

import com.finance.wealth_service.auth.AuthenticatedUser;
import org.springframework.security.core.annotation.AuthenticationPrincipal;

import com.finance.wealth_service.bucket.actions.CreateBucketAction;
import com.finance.wealth_service.bucket.dto.CreateBucketRequest;
import com.finance.wealth_service.bucket.dto.CreateBucketResponse;
import jakarta.validation.Valid;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;

@RestController
@Tag(name = "Buckets", description = "Money allocations")
public class CreateBucket {
    private final CreateBucketAction action;

    public CreateBucket(CreateBucketAction action) {
        this.action = action;
    }

    @PostMapping("/buckets")
    @Operation(summary = "Create a bucket", description = "Creates a bucket with an optional initial amount; a repeat with the same id and content returns 200 with the first record.")
    public ResponseEntity<CreateBucketResponse> create(@AuthenticationPrincipal AuthenticatedUser user,
                                       @Valid @RequestBody CreateBucketRequest request) {
        return action.execute(user, request).respond(CreateBucketResponse::from);
    }
}
