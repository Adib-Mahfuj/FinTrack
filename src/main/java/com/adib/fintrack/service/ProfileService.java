package com.adib.fintrack.service;

import com.adib.fintrack.dto.AuthDto;
import com.adib.fintrack.dto.ChangePasswordRequest;
import com.adib.fintrack.dto.ProfileDto;
import com.adib.fintrack.dto.UpdateProfileRequest;
import com.adib.fintrack.entity.ProfileEntity;
import com.adib.fintrack.exception.ApiException;
import com.adib.fintrack.repository.ProfileRepository;
import com.adib.fintrack.security.AuthRateLimits;
import com.adib.fintrack.util.CooldownGuard;
import com.adib.fintrack.util.JwtUtil;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.AuthenticationException;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.core.userdetails.UsernameNotFoundException;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.Base64;
import java.util.HexFormat;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.regex.Pattern;

@Slf4j
@Service
@RequiredArgsConstructor
public class ProfileService {

    private static final Pattern EMAIL_PATTERN = Pattern.compile("^[^\\s@]+@[^\\s@]+\\.[^\\s@]+$");
    // The version label of the Terms and Privacy Policy the user agreed to, e.g. 2026-12-02
    private static final Pattern TERMS_VERSION_PATTERN = Pattern.compile("^[A-Za-z0-9._-]{1,20}$");
    private static final int MAX_NAME_LENGTH = 100;
    private static final int MAX_EMAIL_LENGTH = 255;
    private static final int MIN_PASSWORD_LENGTH = 8;
    // BCrypt only uses the first 72 bytes, so longer passwords are rejected up front
    private static final int MAX_PASSWORD_BYTES = 72;
    private static final int MAX_IMAGE_URL_LENGTH = 255;

    private static final Duration RESET_TOKEN_TTL = Duration.ofHours(1);
    // Minimum gap between two reset emails for the same account
    private static final Duration RESET_REQUEST_COOLDOWN = Duration.ofSeconds(60);
    // Minimum gap between two activation emails for the same address
    private static final Duration ACTIVATION_EMAIL_COOLDOWN = Duration.ofSeconds(60);
    private static final SecureRandom SECURE_RANDOM = new SecureRandom();
    private static final String INVALID_RESET_LINK = "This reset link is invalid or has expired";

    private final ProfileRepository profileRepository;
    private final EmailService emailService;
    private final PasswordEncoder passwordEncoder;
    private final AuthenticationManager authenticationManager;
    private final JwtUtil jwtUtil;
    private final CooldownGuard cooldownGuard;
    private final AuthRateLimits rateLimits;
    private final DefaultCategoryService defaultCategoryService;

    @Value("${app.activation.url}")
    private String activationURL;

    @Value("${finance.tracker.frontend.url}")
    private String frontendUrl;

    // Profile photos must come from our own Cloudinary account (the app uploads them there)
    @Value("${app.profile-image-prefix:https://res.cloudinary.com/dzz52jay7/}")
    private String profileImagePrefix;

    // Registers an inactive profile and emails the activation link. An account that was never activated
    // can be registered again by its real owner: the unverified data is replaced and a new link is sent,
    // so nobody can block an address by signing up with it first.
    public ProfileDto registerProfile(ProfileDto profileDto, String clientIp) {
        rateLimits.checkRegister(clientIp);

        String fullName = requireFullName(profileDto.getFullName());
        String email = requireEmail(profileDto.getEmail());
        requireValidPassword(profileDto.getPassword());
        String imageUrl = normalizeImageUrl(profileDto.getProfileImageUrl());
        // Optional on purpose: older clients do not send it. The website always does.
        boolean acceptedTerms = Boolean.TRUE.equals(profileDto.getAcceptedTerms());
        String termsVersion = acceptedTerms ? normalizeTermsVersion(profileDto.getTermsVersion()) : null;

        ProfileEntity existing = profileRepository.findByEmailIgnoreCase(email).orElse(null);
        if (existing != null && Boolean.TRUE.equals(existing.getIsActive())) {
            throw new ApiException(HttpStatus.CONFLICT, "An account with this email already exists");
        }

        String cooldownKey = "activation:" + email;
        if (!cooldownGuard.tryAcquire(cooldownKey, ACTIVATION_EMAIL_COOLDOWN)) {
            throw new ApiException(HttpStatus.TOO_MANY_REQUESTS,
                    "An activation email was sent a moment ago. Please check your inbox or wait a minute and try again");
        }

        // Fields are set one by one: client-supplied ids or flags must never reach the database
        boolean isNew = existing == null;
        ProfileEntity profile = isNew ? new ProfileEntity() : existing;
        profile.setFullName(fullName);
        profile.setEmail(email);
        profile.setPassword(passwordEncoder.encode(profileDto.getPassword()));
        profile.setProfileImageUrl(imageUrl);
        profile.setIsActive(false);
        // A new token also invalidates any activation link sent earlier
        profile.setActivationToken(UUID.randomUUID().toString());
        profile.setTermsAcceptedAt(acceptedTerms ? LocalDateTime.now() : null);
        profile.setTermsVersion(termsVersion);
        if (isNew) {
            // A token of an earlier, deleted account with the same email was issued before this moment,
            // so it can never work for this new account
            profile.setPasswordChangedAt(LocalDateTime.now());
        }

        try {
            profile = profileRepository.save(profile);
        } catch (DataIntegrityViolationException e) {
            // Two simultaneous sign-ups with the same email: the unique constraint catches the second
            cooldownGuard.release(cooldownKey);
            throw new ApiException(HttpStatus.CONFLICT, "An account with this email already exists");
        }

        String activationLink = activationURL + "/api/v1.0/activate?token=" + profile.getActivationToken();
        String subject = "Activate your FinTrack account";
        String body = "Click on the following link to activate your FinTrack account: " + activationLink;

        try {
            emailService.sendEmail(profile.getEmail(), subject, body);
        } catch (RuntimeException e) {
            // Without the email the account is unusable, so a new sign-up must not be left stuck behind it
            log.error("Activation email could not be sent for profile {}", profile.getId(), e);
            if (isNew) {
                profileRepository.delete(profile);
            }
            cooldownGuard.release(cooldownKey);
            throw new ApiException(HttpStatus.SERVICE_UNAVAILABLE,
                    "We could not send the activation email. Please try again in a moment");
        }
        return toDto(profile);
    }

    // Kept for callers that still map a DTO to an entity; registration no longer uses it
    public ProfileEntity toEntity(ProfileDto profileDto) {
        return ProfileEntity.builder()
                .id(profileDto.getId())
                .fullName(profileDto.getFullName())
                .email(profileDto.getEmail())
                .password(passwordEncoder.encode(profileDto.getPassword()))
                .profileImageUrl(profileDto.getProfileImageUrl())
                .createdAt(profileDto.getCreatedAt())
                .updatedAt(profileDto.getUpdatedAt())
                .build();
    }

    public ProfileDto toDto(ProfileEntity profileEntity) {
        return ProfileDto.builder()
                .id(profileEntity.getId())
                .fullName(profileEntity.getFullName())
                .email(profileEntity.getEmail())
                .profileImageUrl(profileEntity.getProfileImageUrl())
                .createdAt(profileEntity.getCreatedAt())
                .updatedAt(profileEntity.getUpdatedAt())
                .build();
    }

    // Activates the account and creates its starter categories in one transaction: either both happen or neither.
    // Only the request that really switches the account from inactive to active adds the categories, so opening
    // the link again later never brings back categories the user has deleted.
    @Transactional
    public boolean activateProfile(String activationToken) {
        ProfileEntity profile = profileRepository.findByActivationToken(activationToken).orElse(null);
        if (profile == null) return false;

        if (profileRepository.activateIfInactive(profile.getId(), LocalDateTime.now()) == 1) {
            defaultCategoryService.createFor(profile.getId());
        }
        return true;
    }

    public boolean isAccountActive(String email) {
        return profileRepository.findByEmailIgnoreCase(email)
                .map(ProfileEntity::getIsActive)
                .orElse(false);
    }

    public ProfileEntity getCurrentProfile() {
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        return profileRepository.findByEmailIgnoreCase(authentication.getName())
                .orElseThrow(() -> new UsernameNotFoundException("Profile not found with email: " + authentication.getName()));
    }

    public ProfileDto getPublicProfile(String email) {
        ProfileEntity currentUser;
        if (email == null) {
            currentUser = getCurrentProfile();
        } else {
            currentUser = profileRepository.findByEmailIgnoreCase(email)
                    .orElseThrow(() -> new UsernameNotFoundException("Profile not found with email: " + email));
        }
        return toDto(currentUser);
    }

    // Verifies credentials, then the activation status, and issues a JWT.
    // Too many failed attempts end in 429 before the password is even checked.
    public Map<String, Object> authenticateAndGenerateToken(AuthDto authDto, String clientIp) {
        if (authDto.getEmail() == null || authDto.getEmail().isBlank()
                || authDto.getPassword() == null || authDto.getPassword().isEmpty()) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "Email and password are required");
        }

        String email = normalizeEmail(authDto.getEmail());
        rateLimits.checkLogin(clientIp, email);

        try {
            authenticationManager.authenticate(
                    new UsernamePasswordAuthenticationToken(email, authDto.getPassword()));
        } catch (AuthenticationException e) {
            rateLimits.recordLoginFailure(clientIp, email);
            // One message for unknown emails and wrong passwords, so accounts cannot be enumerated
            throw new ApiException(HttpStatus.UNAUTHORIZED, "Invalid email or password");
        }
        rateLimits.recordLoginSuccess(clientIp, email);

        ProfileEntity profile = profileRepository.findByEmailIgnoreCase(email)
                .orElseThrow(() -> new ApiException(HttpStatus.UNAUTHORIZED, "Invalid email or password"));

        // Only reached with correct credentials
        if (!Boolean.TRUE.equals(profile.getIsActive())) {
            throw new ApiException(HttpStatus.FORBIDDEN, "Account is not active. Please activate your account first.");
        }

        // The token subject is the stored email, which is what the JWT filter looks up later
        String token = jwtUtil.generateToken(profile.getEmail());
        return Map.of(
                "token", token,
                "user", toDto(profile)
        );
    }

    // Updates the display name and photo of the current user (the email is immutable)
    public ProfileDto updateProfile(UpdateProfileRequest request) {
        ProfileEntity profile = getCurrentProfile();

        profile.setFullName(requireFullName(request.getFullName()));
        profile.setProfileImageUrl(normalizeImageUrl(request.getProfileImageUrl()));

        return toDto(profileRepository.save(profile));
    }

    // Changes the password after verifying the current one. Every older token stops working,
    // so a fresh token is returned to keep the current session signed in.
    public String changePassword(ChangePasswordRequest request) {
        ProfileEntity profile = getCurrentProfile();
        String userKey = normalizeEmail(profile.getEmail());
        // Stops a stolen token from being used to guess the current password
        rateLimits.checkChangePassword(userKey);

        String currentPassword = request.getCurrentPassword();
        if (currentPassword == null || !passwordEncoder.matches(currentPassword, profile.getPassword())) {
            rateLimits.recordChangePasswordFailure(userKey);
            throw new ApiException(HttpStatus.BAD_REQUEST, "Current password is incorrect");
        }
        rateLimits.clearChangePassword(userKey);

        requireValidPassword(request.getNewPassword());
        if (request.getNewPassword().equals(currentPassword)) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "New password must be different from the current password");
        }

        profile.setPassword(passwordEncoder.encode(request.getNewPassword()));
        profile.setPasswordChangedAt(LocalDateTime.now());
        // A reset link sent earlier must not outlive the password it was meant to replace
        profile.setPasswordResetToken(null);
        profile.setPasswordResetExpiresAt(null);
        profileRepository.save(profile);

        // Issued after passwordChangedAt, so it passes the filter's check
        return jwtUtil.generateToken(profile.getEmail());
    }

    // Emails a one-hour reset link. Unknown, inactive and cooling-down requests return silently,
    // so the response never reveals whether an account exists. The email is sent in the background,
    // so the response time does not reveal it either.
    public void requestPasswordReset(String rawEmail, String clientIp) {
        String email = requireEmail(rawEmail);
        // Counted before the lookup: the answer must not depend on whether the account exists
        rateLimits.checkForgotPassword(clientIp, email);

        ProfileEntity profile = profileRepository.findByEmailIgnoreCase(email).orElse(null);
        if (profile == null || !Boolean.TRUE.equals(profile.getIsActive())) return;

        LocalDateTime now = LocalDateTime.now();
        LocalDateTime expiresAt = profile.getPasswordResetExpiresAt();
        if (expiresAt != null && expiresAt.minus(RESET_TOKEN_TTL).plus(RESET_REQUEST_COOLDOWN).isAfter(now)) {
            return;
        }

        String token = generateResetToken();
        profile.setPasswordResetToken(hashToken(token));
        profile.setPasswordResetExpiresAt(now.plus(RESET_TOKEN_TTL));
        profileRepository.save(profile);

        String resetLink = frontendUrl.replaceAll("/+$", "") + "/reset-password?token=" + token;
        String subject = "Reset your FinTrack password";
        String body = """
                <p>Hello,</p>
                <p>We received a request to reset your FinTrack password. Use the link below to choose a new one. \
                The link expires in 1 hour.</p>
                <p><a href="%s">Reset your password</a></p>
                <p>If you did not request this, you can safely ignore this email.</p>
                """.formatted(resetLink);

        // A mail failure is logged by the mail service and never shown to the caller
        emailService.sendEmailAsync(profile.getEmail(), subject, body);
    }

    // Sets a new password for a valid, unexpired token and consumes the token
    public void resetPassword(String token, String newPassword) {
        String tokenHash = (token == null || token.isBlank()) ? null : hashToken(token.trim());
        ProfileEntity profile = tokenHash == null
                ? null
                : profileRepository.findByPasswordResetToken(tokenHash).orElse(null);

        // Cheap check first, so an invalid link never costs a password hash
        if (profile == null
                || profile.getPasswordResetExpiresAt() == null
                || profile.getPasswordResetExpiresAt().isBefore(LocalDateTime.now())) {
            throw new ApiException(HttpStatus.BAD_REQUEST, INVALID_RESET_LINK);
        }

        requireValidPassword(newPassword);

        // One conditional UPDATE sets the password, stamps passwordChangedAt (every older JWT stops
        // working) and clears the token, so two simultaneous requests cannot both succeed
        int updated = profileRepository.resetPasswordByToken(
                tokenHash, passwordEncoder.encode(newPassword), LocalDateTime.now());
        if (updated == 0) {
            throw new ApiException(HttpStatus.BAD_REQUEST, INVALID_RESET_LINK);
        }
    }

    private String generateResetToken() {
        byte[] bytes = new byte[32];
        SECURE_RANDOM.nextBytes(bytes);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }

    private String hashToken(String token) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            return HexFormat.of().formatHex(digest.digest(token.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 is not available", e);
        }
    }

    // Validation helpers
    private String requireFullName(String fullName) {
        if (fullName == null || fullName.isBlank()) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "Full name is required");
        }

        String trimmed = fullName.trim();
        if (trimmed.length() > MAX_NAME_LENGTH) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "Full name must be at most " + MAX_NAME_LENGTH + " characters");
        }
        return trimmed;
    }

    // Returns the trimmed, lower-cased email: one address is always one account
    private String requireEmail(String email) {
        if (email == null || email.isBlank()) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "Email is required");
        }

        String trimmed = email.trim();
        if (trimmed.length() > MAX_EMAIL_LENGTH || !EMAIL_PATTERN.matcher(trimmed).matches()) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "Enter a valid email address");
        }
        return normalizeEmail(trimmed);
    }

    private String normalizeEmail(String email) {
        return email.trim().toLowerCase(Locale.ROOT);
    }

    private void requireValidPassword(String password) {
        if (password == null || password.length() < MIN_PASSWORD_LENGTH) {
            throw new ApiException(HttpStatus.BAD_REQUEST,
                    "Password must be at least " + MIN_PASSWORD_LENGTH + " characters");
        }
        if (password.getBytes(StandardCharsets.UTF_8).length > MAX_PASSWORD_BYTES) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "Password is too long");
        }
    }

    // Blank means "no photo"; anything else must be an image uploaded to our own Cloudinary account
    private String normalizeImageUrl(String url) {
        if (url == null || url.isBlank()) return null;

        String trimmed = url.trim();
        if (!trimmed.startsWith(profileImagePrefix)) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "Profile image must be uploaded through FinTrack");
        }
        if (trimmed.length() > MAX_IMAGE_URL_LENGTH) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "Profile image URL is too long");
        }
        return trimmed;
    }

    // Blank means "not given"; anything else must look like a version label
    private String normalizeTermsVersion(String version) {
        if (version == null || version.isBlank()) return null;

        String trimmed = version.trim();
        if (!TERMS_VERSION_PATTERN.matcher(trimmed).matches()) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "Invalid terms version");
        }
        return trimmed;
    }
}