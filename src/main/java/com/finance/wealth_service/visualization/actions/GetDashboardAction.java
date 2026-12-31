package com.finance.wealth_service.visualization.actions;

import com.finance.wealth_service.auth.AuthenticatedUser;

import com.finance.wealth_service.account.entity.Account;
import com.finance.wealth_service.account.repository.AccountRepository;
import com.finance.wealth_service.bucket.entity.Bucket;
import com.finance.wealth_service.bucket.repository.BucketRepository;
import com.finance.wealth_service.goal.entity.Goal;
import com.finance.wealth_service.goal.repository.GoalRepository;
import com.finance.wealth_service.account.port.UserPort;
import com.finance.wealth_service.observability.DashboardFailure;
import com.finance.wealth_service.observability.DashboardResult;
import com.finance.wealth_service.observability.WealthMetrics;
import com.finance.wealth_service.valuation.entity.AccountValuation;
import com.finance.wealth_service.valuation.repository.AccountValuationRepository;
import com.finance.wealth_service.visualization.dto.AccountView;
import com.finance.wealth_service.visualization.dto.BucketView;
import com.finance.wealth_service.visualization.dto.DashboardResponse;
import com.finance.wealth_service.visualization.dto.GoalView;
import org.springframework.stereotype.Service;
import com.finance.wealth_service.exception.NotFoundException;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * Uses one REPEATABLE_READ transaction so every query reads the same snapshot. Under READ COMMITTED,
 * a transfer committed between the account query and the bucket query would show half applied.
 * The annotation sits on the public methods because a call through {@code this} skips the Spring proxy.
 */
@Service
public class GetDashboardAction {
    private final UserPort users;
    private final AccountRepository accounts;
    private final BucketRepository buckets;
    private final GoalRepository goals;
    private final AccountValuationRepository accountValuations;
    private final WealthMetrics metrics;

    public GetDashboardAction(UserPort users, AccountRepository accounts, BucketRepository buckets,
                              GoalRepository goals, WealthMetrics metrics, AccountValuationRepository accountValuations) {
        this.users = users; this.accounts = accounts; this.buckets = buckets; this.goals = goals; this.metrics = metrics;
        this.accountValuations = accountValuations;
    }

    private Map<UUID, AccountValuation> latestValuations(List<Account> userAccounts) {
        if (userAccounts.isEmpty()) {
            return Map.of();
        }
        return accountValuations.findLatestPerAccount(userAccounts.stream().map(Account::getId).toList())
                .stream().collect(Collectors.toMap(AccountValuation::getAccountId, valuation -> valuation));
    }

    private BigDecimal investedOf(AccountValuation valuation, Account account) {
        return valuation.getInvestedMoney() == null ? account.getCurrentAmount() : valuation.getInvestedMoney();
    }

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public DashboardResponse execute(AuthenticatedUser user) {
        long started = System.nanoTime();
        UUID userId = users.findUserId(user).orElseThrow(() -> {
            metrics.recordDashboardFailure(DashboardFailure.NOT_FOUND);
            metrics.recordDashboard(DashboardResult.NOT_FOUND, System.nanoTime() - started);
            return new NotFoundException("User not found");
        });
        try {
            DashboardResponse response = summarise(userId, accountViews(userId));
            metrics.recordDashboard(DashboardResult.OK, System.nanoTime() - started);
            return response;
        } catch (RuntimeException exception) {
            metrics.recordDashboardFailure(DashboardFailure.ERROR);
            metrics.recordDashboard(DashboardResult.ERROR, System.nanoTime() - started);
            throw exception;
        }
    }

    private static <T> BigDecimal sum(List<T> items, Function<T, BigDecimal> amount) {
        return items.stream().map(amount).reduce(BigDecimal.ZERO, BigDecimal::add);
    }

    private static GoalView goalView(Goal goal) {
        return new GoalView(goal.getId(), goal.getGoalAmount(), goal.getGoalObjective(), goal.getVersion());
    }

    private AccountView accountView(Account account, AccountValuation valuation,
                                    List<Bucket> accountBuckets, Map<UUID, List<Goal>> goalsByBucket) {
        List<BucketView> bucketViews = accountBuckets.stream()
                .map(b -> new BucketView(b.getId(), b.getName(), b.getCurrentAmount(),
                        goalsByBucket.getOrDefault(b.getId(), List.of()).stream()
                                .map(GetDashboardAction::goalView).toList(), b.getVersion()))
                .toList();
        BigDecimal allocated = sum(bucketViews, BucketView::currentAmount);
        return new AccountView(account.getId(), account.getName(), account.getCurrentAmount(),
                allocated, account.getCurrentAmount().subtract(allocated),
                valuation == null ? null : valuation.getValue(),
                valuation == null ? null : investedOf(valuation, account),
                bucketViews, account.getVersion());
    }

    public List<AccountView> accountViews(UUID userId) {
        List<Account> userAccounts = accounts.findByUserIdOrderByName(userId);
        Map<UUID, AccountValuation> latest = latestValuations(userAccounts);

        List<Bucket> activeBuckets = buckets.findByUserIdAndArchivedFalseOrderByName(userId);
        Map<UUID, List<Bucket>> bucketsByAccount = activeBuckets.stream()
                .collect(Collectors.groupingBy(Bucket::getAccountId));
        Map<UUID, List<Goal>> goalsByBucket = goals.findByUserId(userId).stream()
                .collect(Collectors.groupingBy(Goal::getBucketId));

        return userAccounts.stream().map(a -> accountView(a, latest.get(a.getId()),
                bucketsByAccount.getOrDefault(a.getId(), List.of()), goalsByBucket)).toList();
    }

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public List<AccountView> accounts(AuthenticatedUser user) {
        UUID userId = users.findUserId(user)
                .orElseThrow(() -> new NotFoundException("User not found"));
        return accountViews(userId);
    }

    /** Money moved in or out since the last valuation has no market price yet, so it counts at cost. */
    private static BigDecimal marketOf(AccountView account) {
        if (account.marketValue() == null) {
            return account.currentAmount();
        }
        BigDecimal movedSinceValuation = account.currentAmount().subtract(account.investedMoney());
        return account.marketValue().add(movedSinceValuation);
    }

    private static DashboardResponse summarise(UUID userId, List<AccountView> accounts) {
        BigDecimal total = sum(accounts, AccountView::currentAmount);
        BigDecimal allocated = sum(accounts, AccountView::allocatedAmount);
        BigDecimal market = sum(accounts, GetDashboardAction::marketOf);
        BigDecimal gain = sum(accounts.stream().filter(a -> a.marketValue() != null).toList(),
                a -> a.marketValue().subtract(a.investedMoney()));
        return new DashboardResponse(userId, total, allocated, total.subtract(allocated), market, gain, accounts);
    }

}
