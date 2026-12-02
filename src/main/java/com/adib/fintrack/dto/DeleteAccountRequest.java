package com.adib.fintrack.dto;

import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

// No @Data: its toString() would print the password
@Getter
@Setter
@NoArgsConstructor
public class DeleteAccountRequest {
    private String password;
}