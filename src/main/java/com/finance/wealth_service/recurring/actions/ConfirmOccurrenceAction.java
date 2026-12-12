package com.finance.wealth_service.recurring.actions;

import com.finance.wealth_service.auth.AuthenticatedUser;
import com.finance.wealth_service.common.Created;
import com.finance.wealth_service.common.DeviceId;
import com.finance.wealth_service.common.Leg;
import com.finance.wealth_service.common.Movement;
import com.finance.wealth_service.common.Occurrence;
import com.finance.wealth_service.exception.ConflictException;
import com.finance.wealth_service.exception.NotFoundException;
import com.finance.wealth_service.exception.WealthException;
import com.finance.wealth_service.observability.WealthMetrics;
import com.finance.wealth_service.recurring.dto.ConfirmOccurrenceRequest;
import com.finance.wealth_service.recurring.entity.Recurring;
import com.finance.wealth_service.recurring.repository.RecurringRepository;
import com.finance.wealth_service.recurring.repository.RecurringSkipRepository;
import com.finance.wealth_service.transaction.actions.CreateTransactionAction;
import com.finance.wealth_service.transaction.entity.Transaction;
import com.finance.wealth_service.transaction.repository.TransactionRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Optional;
import java.util.UUID;

@Service
public class ConfirmOccurrenceAction {

    private static final Logger log = LoggerFactory.getLogger(ConfirmOccurrenceAction.class);
    private static final String OPERATION = "confirm";

    private final RecurringRepository recurringRepository;
    private final RecurringSkipRepository skipRepository;
    private final TransactionRepository transactions;
    private final CreateTransactionAction createTransaction;
    private final TransactionTemplate transactionTemplate;
    private final WealthMetrics metrics;

    public ConfirmOccurrenceAction(RecurringRepository recurringRepository,
                                   RecurringSkipRepository skipRepository,
                                   TransactionRepository transactions,
                                   CreateTransactionAction createTransaction,
                                   TransactionTemplate transactionTemplate,
                                   WealthMetrics metrics) {
        this.recurringRepository = recurringRepository;
        this.skipRepository = skipRepository;
        this.transactions = transactions;
        this.createTransaction = createTransaction;
        this.transactionTemplate = transactionTemplate;
        this.metrics = metrics;
    }

    /** The transaction recorded, or, for an occurrence confirmed before, the one recorded then. */
    public Created<Transaction> execute(AuthenticatedUser user, DeviceId device, UUID recurringId,
                                        ConfirmOccurrenceRequest request) {
        ConfirmOccurrenceRequest body = request == null ? ConfirmOccurrenceRequest.EMPTY : request;
        try {
            Created<Transaction> confirmed = transactionTemplate.execute(_ -> confirm(user, device, recurringId, body));
            Transaction transaction = confirmed.value();
            if (confirmed.isNew()) {
                metrics.recordRecurring(OPERATION, "confirmed");
                log.info("Confirmed occurrence {} of recurring {} as transaction {}",
                        transaction.getOccurrenceOn(), recurringId, transaction.getId());
            } else {
                metrics.recordRecurring(OPERATION, "repeated");
                log.info("Occurrence {} of recurring {} was already confirmed as transaction {}",
                        transaction.getOccurrenceOn(), recurringId, transaction.getId());
            }
            return confirmed;
        } catch (OptimisticLockingFailureException | DataIntegrityViolationException exception) {
            metrics.recordRecurring(OPERATION, "conflict");
            log.warn("Occurrence of recurring {} was handled concurrently: {}",
                    recurringId, exception.getMostSpecificCause().getMessage());
            throw new ConflictException("This occurrence was already handled; refresh to see its current state", exception);
        } catch (NotFoundException exception) {
            metrics.recordRecurring(OPERATION, "not_found");
            log.debug("Recurring {} not found for confirm", recurringId);
            throw exception;
        } catch (WealthException exception) {
            metrics.recordRecurring(OPERATION, "rejected");
            log.info("Rejected confirm of recurring {}: {}", recurringId, exception.getMessage());
            throw exception;
        }
    }

    private Created<Transaction> confirm(AuthenticatedUser user, DeviceId device, UUID recurringId,
                                         ConfirmOccurrenceRequest request) {
        Recurring recurring = recurringRepository
                .findRecurringByIdForUser(user.subject(), user.issuer(), recurringId)
                .orElseThrow(() -> new NotFoundException("Recurring not found"));
        LocalDate occurrence;
        if (request.occurrenceOn() == null) {
            occurrence = DueOccurrence.of(recurring, LocalDate.now());
        } else {
            Optional<Transaction> recorded =
                    transactions.findByRecurringIdAndOccurrenceOn(recurring.getId(), request.occurrenceOn());
            if (recorded.isPresent())
                return Created.repeated(recorded.get());
            if (skipRepository.existsByRecurringIdAndOccurrenceOn(recurring.getId(), request.occurrenceOn()))
                throw new ConflictException("The occurrence on " + request.occurrenceOn() + " was skipped");
            occurrence = DueOccurrence.named(recurring, request.occurrenceOn(), LocalDate.now());
        }

        BigDecimal amount = request.transactionAmount() == null
                ? recurring.getTransactionAmount() : request.transactionAmount();
        LocalDate occurredAt = request.occurredAt() == null ? occurrence : request.occurredAt();
        Movement movement = new Movement(null, user,
                leg(recurring.getProviderAccountId(), recurring.getSourceBucketId()),
                leg(recurring.getDestinationAccountId(), recurring.getDestinationBucketId()),
                amount, recurring.getCategory(), occurredAt, recurring.getName(), null,
                new Occurrence(recurring.getId(), occurrence), device);

        Transaction transaction = createTransaction.execute(movement);
        recurring.advance();
        recurringRepository.saveAndFlush(recurring);
        return Created.made(transaction);
    }

    private static Leg leg(UUID accountId, UUID bucketId) {
        return accountId == null ? null : new Leg(accountId, bucketId);
    }
}
