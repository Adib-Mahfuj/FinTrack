package com.adib.fintrack.controller;

import com.adib.fintrack.dto.DeleteAccountRequest;
import com.adib.fintrack.entity.ProfileEntity;
import com.adib.fintrack.service.AccountDeletionService;
import com.adib.fintrack.service.DataExportService;
import com.adib.fintrack.service.ProfileService;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

import java.time.LocalDate;

// Both endpoints need a valid token (SecurityConfig protects everything that is not listed as public)
@RestController
@RequiredArgsConstructor
public class AccountController {

    private final ProfileService profileService;
    private final AccountDeletionService accountDeletionService;
    private final DataExportService dataExportService;

    // The user's own data as a ZIP (JSON + CSV); never cached because it holds personal data
    @GetMapping("/profile/export")
    public ResponseEntity<byte[]> exportData() {
        ProfileEntity profile = profileService.getCurrentProfile();
        byte[] zip = dataExportService.export(profile);

        return ResponseEntity.ok()
                .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=fintrack-export-" + LocalDate.now() + ".zip")
                .header(HttpHeaders.CACHE_CONTROL, "no-store")
                .contentType(MediaType.parseMediaType("application/zip"))
                .body(zip);
    }

    // POST instead of DELETE: a request body on DELETE has no defined meaning and some proxies drop it
    @PostMapping("/profile/delete")
    public ResponseEntity<Void> deleteAccount(@RequestBody DeleteAccountRequest request) {
        accountDeletionService.deleteAccount(profileService.getCurrentProfile(), request.getPassword());
        return ResponseEntity.noContent().build();
    }
}