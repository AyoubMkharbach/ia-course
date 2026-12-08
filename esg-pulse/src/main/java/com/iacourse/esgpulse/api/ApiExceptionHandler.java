package com.iacourse.esgpulse.api;

import com.iacourse.esgpulse.infrastructure.ai.EsgAnalysisException;
import com.iacourse.esgpulse.infrastructure.security.PromptSecurityException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

@RestControllerAdvice
public class ApiExceptionHandler {

    @ExceptionHandler(PromptSecurityException.class)
    public ProblemDetail handlePromptSecurityViolation(PromptSecurityException ex) {
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(HttpStatus.BAD_REQUEST, ex.getMessage());
        problem.setTitle("Prompt Security Violation");
        problem.setProperty("rule", ex.getViolatedRule());
        return problem;
    }

    @ExceptionHandler(EsgAnalysisException.class)
    public ProblemDetail handleEsgAnalysisError(EsgAnalysisException ex) {
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(HttpStatus.BAD_GATEWAY, ex.getMessage());
        problem.setTitle("ESG Analysis Failure");
        return problem;
    }
}
