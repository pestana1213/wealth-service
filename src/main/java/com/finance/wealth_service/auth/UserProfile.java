package com.finance.wealth_service.auth;

/** The caller's profile from the identity provider. {@code email} is null unless the provider verified it. */
public record UserProfile(String name, String email) {}
