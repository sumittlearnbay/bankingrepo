package com.banking.platform.observability;

import io.micrometer.tracing.Span;
import io.micrometer.tracing.Tracer;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnClass;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication;
import org.springframework.context.annotation.Bean;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.validation.FieldError;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.multipart.MaxUploadSizeExceededException;

import java.net.URI;
import java.util.LinkedHashMap;
import java.util.Map;

@AutoConfiguration
@ConditionalOnWebApplication(type = ConditionalOnWebApplication.Type.SERVLET)
@ConditionalOnClass({RestControllerAdvice.class, ProblemDetail.class, OptimisticLockingFailureException.class})
public class BankingGlobalExceptionAutoConfiguration {

    @Bean
    @ConditionalOnMissingBean
    public BankingGlobalExceptionHandler bankingGlobalExceptionHandler(ObjectProvider<Tracer> tracerProvider) {
        return new BankingGlobalExceptionHandler(tracerProvider);
    }

    @RestControllerAdvice
    public static class BankingGlobalExceptionHandler {

        private final ObjectProvider<Tracer> tracerProvider;

        public BankingGlobalExceptionHandler(ObjectProvider<Tracer> tracerProvider) {
            this.tracerProvider = tracerProvider;
        }

        @ExceptionHandler(MethodArgumentNotValidException.class)
        public ProblemDetail handleValidation(MethodArgumentNotValidException ex) {
            Map<String, String> fieldErrors = new LinkedHashMap<>();
            for (FieldError fe : ex.getBindingResult().getFieldErrors()) {
                fieldErrors.put(fe.getField(), fe.getDefaultMessage());
            }
            ProblemDetail pd = problem(HttpStatus.BAD_REQUEST, "validation-error", "Request validation failed",
                    "One or more request fields are invalid.");
            pd.setProperty("fieldErrors", fieldErrors);
            return pd;
        }

        @ExceptionHandler(HttpMessageNotReadableException.class)
        public ProblemDetail handleMalformedJson(HttpMessageNotReadableException ex) {
            return problem(HttpStatus.BAD_REQUEST, "malformed-json", "Malformed JSON request",
                    "Request body could not be parsed as valid JSON.");
        }

        @ExceptionHandler(OptimisticLockingFailureException.class)
        public ProblemDetail handleOptimisticLock(OptimisticLockingFailureException ex) {
            return problem(HttpStatus.CONFLICT, "optimistic-lock-conflict", "Concurrent update conflict",
                    "Record was updated concurrently by another operation. Refresh and retry.");
        }

        @ExceptionHandler(MaxUploadSizeExceededException.class)
        public ProblemDetail handleMaxUpload(MaxUploadSizeExceededException ex) {
            return problem(HttpStatus.PAYLOAD_TOO_LARGE, "upload-too-large", "Uploaded file exceeds allowed size",
                    "Maximum allowed document upload size exceeded.");
        }

        @ExceptionHandler(IllegalArgumentException.class)
        public ProblemDetail handleIllegalArgument(IllegalArgumentException ex) {
            return problem(HttpStatus.BAD_REQUEST, "invalid-argument", "Invalid request parameter",
                    ex.getMessage() != null ? ex.getMessage() : "Invalid request");
        }

        private ProblemDetail problem(HttpStatus status, String slug, String title, String detail) {
            ProblemDetail pd = ProblemDetail.forStatusAndDetail(status, detail);
            pd.setType(URI.create("https://banking.enterprise/errors/" + slug));
            pd.setTitle(title);
            Tracer tracer = tracerProvider.getIfAvailable();
            Span current = tracer != null ? tracer.currentSpan() : null;
            pd.setProperty("traceId", current != null ? current.context().traceId() : "local");
            return pd;
        }
    }
}
