package com.finance.wealth_service.account.actions;

import com.finance.wealth_service.account.AccountType;
import com.finance.wealth_service.account.dto.CreateAccountRequest;
import com.finance.wealth_service.account.entity.Account;
import com.finance.wealth_service.account.repository.AccountRepository;
import com.finance.wealth_service.account.port.UserPort;
import com.finance.wealth_service.auth.AuthenticatedUser;
import com.finance.wealth_service.common.Created;
import com.finance.wealth_service.common.RepeatedCreate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import java.math.BigDecimal;
import java.util.UUID;

@Service
public class CreateAccountAction {
    private final AccountRepository accounts;
    private final UserPort users;

    public CreateAccountAction(AccountRepository accounts, UserPort users) {
        this.accounts = accounts;
        this.users = users;
    }

    @Transactional
    public Created<Account> execute(AuthenticatedUser user, CreateAccountRequest request) {
        UUID userId = users.requireUserId(user);
        String name = request.name().strip();
        BigDecimal amount = request.currentAmount() == null ? BigDecimal.ZERO : request.currentAmount();
        AccountType type = request.type() == null ? AccountType.SAVINGS : request.type();
        return RepeatedCreate.of(request.id(),
                        () -> accounts.findOwnedBy(request.id(), user.subject(), user.issuer()),
                        () -> accounts.existsById(request.id()),
                        account -> account.getName().equals(name)
                                && RepeatedCreate.sameAmount(amount, account.getCurrentAmount())
                                && account.getType() == type,
                        "Account")
                .map(Created::repeated)
                .orElseGet(() -> Created.made(accounts.save(new Account(request.id(), userId, name, amount, type))));
    }
}
