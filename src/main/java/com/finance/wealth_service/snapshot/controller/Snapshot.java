package com.finance.wealth_service.snapshot.controller;

import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.finance.wealth_service.auth.AuthenticatedUser;
import com.finance.wealth_service.snapshot.action.GetSnapshot;
import com.finance.wealth_service.snapshot.dto.SnapshotResponse;

import io.swagger.v3.oas.annotations.tags.Tag;

@RestController
@RequestMapping("v1/snapshot")
@Tag(name = "snapshot", description = "Export of everything the signed-in user owns.")
public class Snapshot {

  private final GetSnapshot getSnapshot;

  public Snapshot(GetSnapshot getSnapshot) {
    this.getSnapshot = getSnapshot;
  }

  @GetMapping
  public SnapshotResponse getSnapshot(@AuthenticationPrincipal AuthenticatedUser user) {
    return getSnapshot.getSnapshot(user);
  }
}
