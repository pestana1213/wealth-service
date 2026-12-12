package com.finance.wealth_service.account.actions;

import com.finance.wealth_service.account.dto.CreateAccountResponse;
import com.finance.wealth_service.account.dto.UpdateAccountRequest;
import com.finance.wealth_service.account.entity.Account;
import com.finance.wealth_service.account.repository.AccountRepository;
import com.finance.wealth_service.auth.AuthenticatedUser;
import com.finance.wealth_service.exception.StaleVersionException;
import com.finance.wealth_service.observability.StaleRecord;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.UUID;
import com.finance.wealth_service.exception.NotFoundException;

@Service
public class UpdateAccountAction {
    private final AccountRepository accounts;

    public UpdateAccountAction(AccountRepository accounts) {
        this.accounts = accounts;
    }

    @Transactional
    public Account execute(AuthenticatedUser user, UUID accountId, UpdateAccountRequest request) {
        Account account = accounts.findOwnedBy(accountId, user.subject(), user.issuer())
                .orElseThrow(() -> new NotFoundException("Account not found"));
        StaleVersionException.check(StaleRecord.ACCOUNT, request.version(), account.getVersion(),
                () -> CreateAccountResponse.from(account));
        if (request.name() != null) {
            account.setName(request.name().strip());
        }
        if (request.type() != null) {
            account.setType(request.type());
        }
        return accounts.saveAndFlush(account);
    }
}
