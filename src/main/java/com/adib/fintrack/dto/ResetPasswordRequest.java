package com.adib.fintrack.dto;

import lombok.Getter;
import lombok.Setter;

// No @Data: its toString() would print the new password
@Getter
@Setter
public class ResetPasswordRequest {
    private String token;
    private String newPassword;
}