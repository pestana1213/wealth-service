package com.finance.wealth_service.clientconfig.controller;

import com.finance.wealth_service.clientconfig.dto.ClientConfigResponse;
import com.finance.wealth_service.exception.NotFoundException;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@Tag(name = "Client config", description = "How apps sign in to this server")
public class GetClientConfig {
    private final String issuer;
    private final String clientId;

    public GetClientConfig(@Value("${wealth.client.issuer}") String issuer,
                           @Value("${wealth.client.client-id:}") String clientId) {
        this.issuer = issuer;
        this.clientId = clientId;
    }

    @GetMapping("/client-config")
    @Operation(summary = "Get the public client apps use to sign in",
            description = "Public. Returns the identity provider issuer and the public PKCE client id. Answers 404 when the server has no public client configured.")
    public ClientConfigResponse get() {
        if (clientId == null || clientId.isBlank()) {
            throw new NotFoundException("This server has no public client for apps; set OIDC_PUBLIC_CLIENT_ID");
        }
        return new ClientConfigResponse(issuer, clientId);
    }
}
