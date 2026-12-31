package com.finance.wealth_service.snapshot.action;

import com.finance.wealth_service.account.port.UserPort;
import com.finance.wealth_service.account.repository.AccountRepository;
import com.finance.wealth_service.bucket.repository.BucketRepository;
import com.finance.wealth_service.exception.NotFoundException;
import com.finance.wealth_service.goal.repository.GoalPhotoRepository;
import com.finance.wealth_service.goal.repository.GoalRepository;
import com.finance.wealth_service.observability.SnapshotResult;
import com.finance.wealth_service.observability.WealthMetrics;
import com.finance.wealth_service.recurring.repository.RecurringRepository;
import com.finance.wealth_service.recurring.repository.RecurringSkipRepository;
import com.finance.wealth_service.transaction.repository.TransactionRepository;
import com.finance.wealth_service.valuation.repository.AccountValuationRepository;
import org.springframework.stereotype.Service;

import com.finance.wealth_service.auth.AuthenticatedUser;
import com.finance.wealth_service.snapshot.dto.SnapshotResponse;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import java.util.UUID;

@Service
public class GetSnapshot {

  private final UserPort users;
  private final AccountRepository accounts;
  private final BucketRepository buckets;
  private final GoalRepository goals;
  private final GoalPhotoRepository goalPhotos;
  private final TransactionRepository transactions;
  private final AccountValuationRepository valuations;
  private final RecurringRepository recurring;
  private final RecurringSkipRepository skips;
  private final WealthMetrics metrics;

  public GetSnapshot(UserPort users,
                     AccountRepository accounts,
                     BucketRepository buckets,
                     GoalRepository goals,
                     GoalPhotoRepository goalPhotos,
                     TransactionRepository transactions,
                     AccountValuationRepository valuations,
                     RecurringRepository recurring,
                     RecurringSkipRepository skips,
                     WealthMetrics metrics) {
    this.users = users;
    this.accounts = accounts;
    this.buckets = buckets;
    this.goals = goals;
    this.goalPhotos = goalPhotos;
    this.transactions = transactions;
    this.valuations = valuations;
    this.recurring = recurring;
    this.skips = skips;
    this.metrics = metrics;
  }

  /**
   * REPEATABLE_READ makes all eight queries read one moment. Under READ COMMITTED a movement
   * saved between two queries would arrive without the balance it changed.
   */
  @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
  public SnapshotResponse getSnapshot(AuthenticatedUser user) {
    long started = System.nanoTime();
    try {
      SnapshotResponse snapshot = read(user);
      metrics.recordSnapshot(SnapshotResult.OK, System.nanoTime() - started);
      metrics.recordSnapshotRows(rows(snapshot));
      return snapshot;
    } catch (NotFoundException notProvisioned) {
      metrics.recordSnapshot(SnapshotResult.NOT_FOUND, System.nanoTime() - started);
      throw notProvisioned;
    } catch (RuntimeException failure) {
      metrics.recordSnapshot(SnapshotResult.ERROR, System.nanoTime() - started);
      throw failure;
    }
  }

  private SnapshotResponse read(AuthenticatedUser user) {
    UUID userId = users.requireUserId(user);
    return new SnapshotResponse(
            accounts.findByUserIdOrderByName(userId).stream().map(SnapshotResponse.AccountItem::from).toList(),
            buckets.findByUserId(userId).stream().map(SnapshotResponse.BucketItem::from).toList(),
            goals.findAllForSnapshot(userId).stream().map(SnapshotResponse.GoalItem::from).toList(),
            goalPhotos.findAllForSnapshot(userId).stream().map(SnapshotResponse.GoalPhotoItem::from).toList(),
            transactions.findByUserId(userId).stream().map(SnapshotResponse.TransactionItem::from).toList(),
            valuations.findAllForSnapshot(userId).stream().map(SnapshotResponse.ValuationItem::from).toList(),
            recurring.findAllForUser(user.subject(), user.issuer()).stream().map(SnapshotResponse.RecurringItem::from).toList(),
            skips.findAllForSnapshot(userId).stream().map(SnapshotResponse.SkipItem::from).toList());
  }

  private static int rows(SnapshotResponse s) {
    return s.accounts().size() + s.buckets().size() + s.goals().size() + s.goalPhotos().size()
            + s.transactions().size() + s.valuations().size() + s.recurring().size() + s.skips().size();
  }
}
