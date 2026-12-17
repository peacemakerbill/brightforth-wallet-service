package com.brightforth.wallet.models.dto;

import jakarta.validation.constraints.NotBlank;
import lombok.Data;

@Data
public class UpdatePochiPhoneRequest {

    @NotBlank
    private String pochiPhoneNumber;
}