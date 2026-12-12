package com.finance.wealth_service.account;

import com.finance.wealth_service.account.entity.User;
import com.finance.wealth_service.account.port.UserPort;
import com.finance.wealth_service.account.repository.UserRepository;
import com.finance.wealth_service.auth.AuthenticatedUser;
import com.finance.wealth_service.support.TestUsers;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.transaction.annotation.Transactional;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;

/** Work without a request (the AUTO job) knows only the local user id and needs the token identity back. */
@SpringBootTest
@Transactional
class UserIdentityTests {
    @Autowired UserPort userPort;
    @Autowired UserRepository users;

    @Test
    void provisionedUserMapsBackToItsIssuerAndSubject() {
        User user = users.saveAndFlush(TestUsers.newUser("Identity"));

        assertThat(userPort.findIdentity(user.getId()))
                .contains(new AuthenticatedUser(user.getIssuer(), user.getSubject()));
    }

    @Test
    void identityRoundTripsThroughFindUserId() {
        User user = users.saveAndFlush(TestUsers.newUser("Round trip"));

        AuthenticatedUser identity = userPort.findIdentity(user.getId()).orElseThrow();

        assertThat(userPort.findUserId(identity)).contains(user.getId());
    }

    @Test
    void unknownUserIdIsEmpty() {
        assertThat(userPort.findIdentity(UUID.randomUUID())).isEmpty();
    }

    @Test
    void nullUserIdIsRejected() {
        assertThatNullPointerException().isThrownBy(() -> userPort.findIdentity(null));
    }
}
