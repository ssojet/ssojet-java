package com.ssojet.management;

import com.ssojet.ConfigurationException;
import java.time.Duration;

/**
 * Retry policy. Off by default ({@link #none()}). A rate-limited request (429, or SSOJet's 401 with
 * error code 1030) is always safe to retry. A 5xx answer or a network failure is retried only for
 * GET, PUT and DELETE, which SSOJet treats as idempotent: a POST may already have taken effect, so
 * it is never repeated after one. {@code Retry-After} is honoured.
 *
 * @param maxRetries retries after the first attempt
 * @param baseDelay first backoff delay; doubles each retry, with jitter
 * @param maxDelay upper bound of one backoff delay
 * @param maxRetryAfter a {@code Retry-After} longer than this is not waited for: the error is
 *     thrown
 */
public record RetryOptions(
    int maxRetries, Duration baseDelay, Duration maxDelay, Duration maxRetryAfter) {

  /**
   * Validates the policy.
   *
   * @param maxRetries retries after the first attempt
   * @param baseDelay first backoff delay
   * @param maxDelay upper bound of one delay
   * @param maxRetryAfter longest Retry-After honoured
   */
  public RetryOptions {
    if (maxRetries < 0 || maxRetries > 10) {
      throw new ConfigurationException("maxRetries must be between 0 and 10");
    }
    for (Duration d : new Duration[] {baseDelay, maxDelay, maxRetryAfter}) {
      if (d == null || d.isNegative()) {
        throw new ConfigurationException("retry delays must not be negative");
      }
    }
  }

  /**
   * No retries (the default).
   *
   * @return the policy
   */
  public static RetryOptions none() {
    return new RetryOptions(
        0, Duration.ofMillis(500), Duration.ofSeconds(8), Duration.ofSeconds(60));
  }

  /**
   * Up to {@code maxRetries} retries with the default delays (500 ms base, 8 s cap, Retry-After up
   * to 60 s).
   *
   * @param maxRetries retries after the first attempt
   * @return the policy
   */
  public static RetryOptions of(int maxRetries) {
    return new RetryOptions(
        maxRetries, Duration.ofMillis(500), Duration.ofSeconds(8), Duration.ofSeconds(60));
  }
}
