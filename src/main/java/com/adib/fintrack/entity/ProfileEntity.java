package com.adib.fintrack.entity;

import jakarta.persistence.*;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;
import lombok.ToString;
import org.hibernate.annotations.CreationTimestamp;
import org.hibernate.annotations.UpdateTimestamp;

import java.time.LocalDateTime;

@Entity
@Table(name = "tbl_profiles")
@Data
// Secrets must never end up in logs through toString()
@ToString(exclude = {"password", "activationToken", "passwordResetToken"})
@AllArgsConstructor
@NoArgsConstructor
@Builder
public class ProfileEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    private String fullName;
    // Unique case-insensitively through the lower(email) index created in V1__init_schema.sql
    private String email;
    private String password;
    private String profileImageUrl;
    @Column(updatable = false)
    @CreationTimestamp
    private LocalDateTime createdAt;
    @UpdateTimestamp
    private LocalDateTime updatedAt;
    private Boolean isActive;
    private String activationToken;
    // SHA-256 hash of the emailed reset token; the raw token is never stored
    private String passwordResetToken;
    private LocalDateTime passwordResetExpiresAt;
    // Tokens issued before this moment are rejected; null means the password was never changed
    private LocalDateTime passwordChangedAt;
    // When the user agreed to the Terms and Privacy Policy at sign-up, and to which version (null for older accounts)
    private LocalDateTime termsAcceptedAt;
    private String termsVersion;
    // When the user hid the getting-started checklist; null while it is still shown
    private LocalDateTime onboardingDismissedAt;
    // When the user finished or skipped the welcome setup (currency, first transaction); null until then
    private LocalDateTime welcomeCompletedAt;

    @PrePersist
    public void prePersist() {
        if (this.isActive == null) {
            isActive = false;
        }
    }

}