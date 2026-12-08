package com.iacourse.esgpulse.infrastructure.ai;

public class EsgAnalysisException extends RuntimeException {

    public EsgAnalysisException(String message) {
        super(message);
    }

    public EsgAnalysisException(String message, Throwable cause) {
        super(message, cause);
    }
}
