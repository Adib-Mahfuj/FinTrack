package com.adib.fintrack.controller;

import com.adib.fintrack.dto.AuthDto;
import com.adib.fintrack.dto.ChangePasswordRequest;
import com.adib.fintrack.dto.ForgotPasswordRequest;
import com.adib.fintrack.dto.ProfileDto;
import com.adib.fintrack.dto.ResetPasswordRequest;
import com.adib.fintrack.dto.UpdateProfileRequest;
import com.adib.fintrack.security.ClientIpResolver;
import com.adib.fintrack.service.ProfileService;
import jakarta.servlet.http.HttpServletRequest;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.Map;

@RestController
@RequiredArgsConstructor
public class ProfileController {

    private final ProfileService profileService;
    private final ClientIpResolver clientIpResolver;

    @PostMapping("/register")
    public ResponseEntity<ProfileDto> registerProfile(@RequestBody ProfileDto profileDto, HttpServletRequest request) {
        ProfileDto registeredProfile = profileService.registerProfile(profileDto, clientIpResolver.resolve(request));
        return ResponseEntity.status(HttpStatus.CREATED).body(registeredProfile);
    }

    @GetMapping("/activate")
    public ResponseEntity<String> activateProfile(@RequestParam String token) {
        boolean isActivated = profileService.activateProfile(token);
        if (isActivated) {
            return ResponseEntity.status(HttpStatus.OK).body("Profile activated successfully");
        } else {
            return ResponseEntity.status(HttpStatus.BAD_REQUEST).body("Invalid activation Token");
        }
    }

    // Failures (401 bad credentials, 403 inactive account, 429 too many attempts) are returned as JSON
    // by GlobalExceptionHandler
    @PostMapping("/login")
    public ResponseEntity<Map<String, Object>> login(@RequestBody AuthDto authDto, HttpServletRequest request) {
        return ResponseEntity.ok(profileService.authenticateAndGenerateToken(authDto, clientIpResolver.resolve(request)));
    }

    // Always answers the same way, whether or not the email belongs to an account
    @PostMapping("/forgot-password")
    public ResponseEntity<Map<String, String>> forgotPassword(@RequestBody ForgotPasswordRequest body,
                                                              HttpServletRequest request) {
        profileService.requestPasswordReset(body.getEmail(), clientIpResolver.resolve(request));
        return ResponseEntity.ok(Map.of("message", "If an account exists for this email, a reset link has been sent"));
    }

    @PostMapping("/reset-password")
    public ResponseEntity<Map<String, String>> resetPassword(@RequestBody ResetPasswordRequest request) {
        profileService.resetPassword(request.getToken(), request.getNewPassword());
        return ResponseEntity.ok(Map.of("message", "Password has been reset successfully"));
    }

    @GetMapping("/profile")
    public ResponseEntity<ProfileDto> getPublicProfile() {
        ProfileDto profileDto = profileService.getPublicProfile(null);
        return ResponseEntity.ok(profileDto);
    }

    @PutMapping("/profile")
    public ResponseEntity<ProfileDto> updateProfile(@RequestBody UpdateProfileRequest request) {
        return ResponseEntity.ok(profileService.updateProfile(request));
    }

    // Returns a fresh token: the old ones stop working, but this session stays signed in
    @PutMapping("/profile/password")
    public ResponseEntity<Map<String, String>> changePassword(@RequestBody ChangePasswordRequest request) {
        String newToken = profileService.changePassword(request);
        return ResponseEntity.ok(Map.of(
                "message", "Password updated successfully",
                "token", newToken
        ));
    }
}