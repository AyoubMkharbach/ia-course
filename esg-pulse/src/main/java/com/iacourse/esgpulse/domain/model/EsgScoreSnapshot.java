package com.iacourse.esgpulse.domain.model;

import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;

import java.util.List;

public record EsgScoreSnapshot(
        @NotBlank String companyId,
        @NotBlank String companyName,
        @NotBlank String sector,
        @NotBlank String period,
        @DecimalMin("0.0") @DecimalMax("100.0") double globalScore,
        @DecimalMin("0.0") @DecimalMax("100.0") double environmentalScore,
        @DecimalMin("0.0") @DecimalMax("100.0") double socialScore,
        @DecimalMin("0.0") @DecimalMax("100.0") double governanceScore,
        @NotNull List<String> keyEvents
) {
}
