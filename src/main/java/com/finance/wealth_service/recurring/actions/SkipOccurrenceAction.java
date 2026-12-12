package com.finance.wealth_service.recurring.actions;

import com.finance.wealth_service.auth.AuthenticatedUser;
import com.finance.wealth_service.common.Created;
import com.finance.wealth_service.exception.ConflictException;
import com.finance.wealth_service.exception.NotFoundException;
import com.finance.wealth_service.exception.WealthException;
import com.finance.wealth_service.observability.RecurringOperation;
import com.finance.wealth_service.observability.RecurringResult;
import com.finance.wealth_service.observability.WealthMetrics;
import com.finance.wealth_service.recurring.dto.SkipOccurrenceRequest;
import com.finance.wealth_service.recurring.entity.Recurring;
import com.finance.wealth_service.recurring.entity.RecurringSkip;
import com.finance.wealth_service.recurring.repository.RecurringRepository;
import com.finance.wealth_service.recurring.repository.RecurringSkipRepository;
import com.finance.wealth_service.transaction.repository.TransactionRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.LocalDate;
import java.util.UUID;

@Service
public class SkipOccurrenceAction {

    private static final Logger log = LoggerFactory.getLogger(SkipOccurrenceAction.class);

    private final RecurringRepository recurringRepository;
    private final RecurringSkipRepository skipRepository;
    private final TransactionRepository transactions;
    private final TransactionTemplate transactionTemplate;
    private final WealthMetrics metrics;

    public SkipOccurrenceAction(RecurringRepository recurringRepository,
                                RecurringSkipRepository skipRepository,
                                TransactionRepository transactions,
                                TransactionTemplate transactionTemplate,
                                WealthMetrics metrics) {
        this.recurringRepository = recurringRepository;
        this.skipRepository = skipRepository;
        this.transactions = transactions;
        this.transactionTemplate = transactionTemplate;
        this.metrics = metrics;
    }

    public Created<LocalDate> execute(AuthenticatedUser user, UUID recurringId, SkipOccurrenceRequest request) {
        SkipOccurrenceRequest body = request == null ? SkipOccurrenceRequest.EMPTY : request;
        try {
            Created<LocalDate> skipped = transactionTemplate.execute(_ -> skip(user, recurringId, body));
            if (skipped.isNew()) {
                metrics.recordRecurring(RecurringOperation.SKIP, RecurringResult.SKIPPED);
                log.info("Skipped occurrence {} of recurring {}", skipped.value(), recurringId);
            } else {
                metrics.recordRecurring(RecurringOperation.SKIP, RecurringResult.REPEATED);
                log.info("Occurrence {} of recurring {} was already skipped", skipped.value(), recurringId);
            }
            return skipped;
        } catch (OptimisticLockingFailureException | DataIntegrityViolationException exception) {
            metrics.recordRecurring(RecurringOperation.SKIP, RecurringResult.CONFLICT);
            log.warn("Occurrence of recurring {} was handled concurrently: {}",
                    recurringId, exception.getMostSpecificCause().getMessage());
            throw new ConflictException("This occurrence was already handled; refresh to see its current state", exception);
        } catch (NotFoundException exception) {
            metrics.recordRecurring(RecurringOperation.SKIP, RecurringResult.NOT_FOUND);
            log.debug("Recurring {} not found for skip", recurringId);
            throw exception;
        } catch (WealthException exception) {
            metrics.recordRecurring(RecurringOperation.SKIP, RecurringResult.REJECTED);
            log.info("Rejected skip of recurring {}: {}", recurringId, exception.getMessage());
            throw exception;
        }
    }

    private Created<LocalDate> skip(AuthenticatedUser user, UUID recurringId, SkipOccurrenceRequest request) {
        Recurring recurring = recurringRepository
                .findRecurringByIdForUser(user.subject(), user.issuer(), recurringId)
                .orElseThrow(() -> new NotFoundException("Recurring not found"));
        LocalDate occurrence;
        if (request.occurrenceOn() == null) {
            occurrence = DueOccurrence.of(recurring, LocalDate.now());
        } else {
            if (skipRepository.existsByRecurringIdAndOccurrenceOn(recurring.getId(), request.occurrenceOn()))
                return Created.repeated(request.occurrenceOn());
            if (transactions.findByRecurringIdAndOccurrenceOn(recurring.getId(), request.occurrenceOn()).isPresent())
                throw new ConflictException("The occurrence on " + request.occurrenceOn() + " was already recorded");
            occurrence = DueOccurrence.named(recurring, request.occurrenceOn(), LocalDate.now());
        }

        skipRepository.saveAndFlush(new RecurringSkip(recurring.getId(), occurrence));
        recurring.advance();
        recurringRepository.saveAndFlush(recurring);
        return Created.made(occurrence);
    }
}
