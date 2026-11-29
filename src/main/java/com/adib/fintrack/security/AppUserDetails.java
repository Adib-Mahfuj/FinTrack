package com.adib.fintrack.security;

import org.springframework.security.core.userdetails.User;

import java.time.LocalDateTime;
import java.util.Collections;

// Spring's User plus the moment the password last changed (so the JWT filter can reject older tokens)
// and the activation status (so a token of an inactive account is never accepted)
public class AppUserDetails extends User {

    private final LocalDateTime passwordChangedAt;
    private final boolean active;

    public AppUserDetails(String username, String password, LocalDateTime passwordChangedAt, boolean active) {
        super(username, password, Collections.emptyList());
        this.passwordChangedAt = passwordChangedAt;
        this.active = active;
    }

    public LocalDateTime getPasswordChangedAt() {
        return passwordChangedAt;
    }

    // Not Spring's "enabled": login still reports an inactive account with its own 403 message
    public boolean isActive() {
        return active;
    }
}