package com.finance.wealth_service.account.port;

import com.finance.wealth_service.auth.AuthenticatedUser;

import java.util.Optional;
import java.util.UUID;

/** Maps the token's identity to the local user id. */
public interface UserPort {

    Optional<UUID> findUserId(AuthenticatedUser user);

    /** Throws NotFoundException, a 404, when the caller never called {@code POST /users/me}. */
    UUID requireUserId(AuthenticatedUser user);

    /** Returns the token identity of a local user, for jobs that run without a request. */
    Optional<AuthenticatedUser> findIdentity(UUID userId);
}
