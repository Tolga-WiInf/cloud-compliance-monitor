package io.compliance.scanner.service;

import io.github.resilience4j.circuitbreaker.CallNotPermittedException;
import io.github.resilience4j.circuitbreaker.CircuitBreaker;
import io.github.resilience4j.circuitbreaker.CircuitBreakerConfig;
import io.github.resilience4j.circuitbreaker.CircuitBreakerRegistry;
import io.github.resilience4j.core.IntervalFunction;
import io.github.resilience4j.retry.Retry;
import io.github.resilience4j.retry.RetryConfig;
import io.github.resilience4j.retry.RetryRegistry;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.function.Supplier;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

@Service
public class TargetProbeService {

    private static final Logger log = LoggerFactory.getLogger(TargetProbeService.class);

    public record ProbeOutcome(boolean reachable, int statusCode, boolean hasSecurityHeader, String detail) {}

    public static class ProbeException extends RuntimeException {
        public ProbeException(String message, Throwable cause) {
            super(message, cause);
        }
        public ProbeException(String message) {
            super(message);
        }
    }

    private final HttpClient httpClient;
    private final Duration requestTimeout;
    private final RetryRegistry retryRegistry;
    private final CircuitBreakerRegistry circuitBreakerRegistry;

    public TargetProbeService(
            @Value("${scanner.http-timeout-ms:2000}") long timeoutMs,
            @Value("${scanner.max-retries:4}") int maxRetries) {
        this.requestTimeout = Duration.ofMillis(timeoutMs);
        this.httpClient = HttpClient.newBuilder()
                .connectTimeout(this.requestTimeout)
                .build();

        RetryConfig retryConfig = RetryConfig.custom()
                .maxAttempts(maxRetries)
                .intervalFunction(IntervalFunction.ofExponentialRandomBackoff(250L, 2.0, 0.5))
                .retryExceptions(ProbeException.class)
                .build();
        this.retryRegistry = RetryRegistry.of(retryConfig);

        CircuitBreakerConfig cbConfig = CircuitBreakerConfig.custom()
                .slidingWindowSize(6)
                .minimumNumberOfCalls(4)
                .failureRateThreshold(50.0f)
                .waitDurationInOpenState(Duration.ofSeconds(15))
                .permittedNumberOfCallsInHalfOpenState(2)
                .recordExceptions(ProbeException.class)
                .build();
        this.circuitBreakerRegistry = CircuitBreakerRegistry.of(cbConfig);
    }

    public ProbeOutcome probe(String workloadName, String url) {
        CircuitBreaker cb = circuitBreakerRegistry.circuitBreaker("probe-" + workloadName);
        Retry retry = retryRegistry.retry("probe-" + workloadName);

        retry.getEventPublisher().onRetry(event ->
                log.warn("HTTP probe retry #{} for '{}' ({}) due to: {}",
                        event.getNumberOfRetryAttempts(), workloadName, url,
                        event.getLastThrowable() != null ? event.getLastThrowable().getMessage() : "unknown"));

        cb.getEventPublisher().onStateTransition(event ->
                log.warn("CircuitBreaker '{}' state transition: {}", workloadName, event.getStateTransition()));

        Supplier<ProbeOutcome> protectedCall = Retry.decorateSupplier(
                retry,
                CircuitBreaker.decorateSupplier(cb, () -> executeSingleProbe(workloadName, url))
        );

        try {
            return protectedCall.get();
        } catch (CallNotPermittedException ex) {
            log.error("CircuitBreaker OPEN for '{}' - fast-failing probe", workloadName);
            return new ProbeOutcome(false, 0, false, "CircuitBreaker OPEN for target " + workloadName);
        } catch (Exception ex) {
            log.error("Probe exhausted all retries for '{}': {}", workloadName, ex.getMessage());
            return new ProbeOutcome(false, 0, false, "Endpoint probe failed: " + ex.getMessage());
        }
    }

    private ProbeOutcome executeSingleProbe(String workloadName, String url) {
        HttpRequest request = HttpRequest.newBuilder()
                .uri(URI.create(url))
                .timeout(requestTimeout)
                .GET()
                .build();
        try {
            HttpResponse<String> response = httpClient.send(request, HttpResponse.BodyHandlers.ofString());
            int status = response.statusCode();
            if (status >= 500) {
                throw new ProbeException("Target '" + workloadName + "' returned HTTP " + status);
            }
            boolean hasSecHeader = response.headers().firstValue("X-Content-Type-Options").isPresent();
            log.info("HTTP probe succeeded for '{}' ({}) -> HTTP {}, X-Content-Type-Options={}",
                    workloadName, url, status, hasSecHeader);
            return new ProbeOutcome(status >= 200 && status < 400, status, hasSecHeader,
                    "HTTP " + status + (hasSecHeader ? " (Security headers present)" : " (Missing X-Content-Type-Options)"));
        } catch (IOException ex) {
            throw new ProbeException("I/O or Timeout (" + requestTimeout.toMillis() + "ms) probing " + url + ": " + ex.getMessage(), ex);
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            throw new ProbeException("Probe interrupted for " + url, ex);
        }
    }
}
