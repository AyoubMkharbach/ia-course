package com.iacourse.esgpulse.infrastructure.security;

public class PromptSecurityException extends RuntimeException {

    private final String violatedRule;

    public PromptSecurityException(String violatedRule, String message) {
        super(message);
        this.violatedRule = violatedRule;
    }

    public String getViolatedRule() {
        return violatedRule;
    }
}
