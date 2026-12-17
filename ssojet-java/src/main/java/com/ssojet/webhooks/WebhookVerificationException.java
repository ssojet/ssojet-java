package com.ssojet.webhooks;

import com.ssojet.SSOJetException;

/**
 * A webhook delivery failed verification. Answer 400 and do not act on it. The message never
 * contains the secret.
 */
public final class WebhookVerificationException extends SSOJetException {
  private static final long serialVersionUID = 1L;

  /** Why verification failed. */
  public enum Reason {
    /** A required header is missing or repeated. */
    MISSING_HEADER,
    /** {@code webhook-timestamp} is not a number. */
    INVALID_TIMESTAMP,
    /** The delivery is older than the tolerance. */
    TIMESTAMP_TOO_OLD,
    /** The delivery is dated too far in the future. */
    TIMESTAMP_IN_FUTURE,
    /** No {@code v1} signature matched. */
    NO_MATCHING_SIGNATURE,
    /** The body is not a JSON object. */
    INVALID_PAYLOAD
  }

  private final Reason reason;

  WebhookVerificationException(Reason reason, String message) {
    super("webhook_verification_failed", message, null);
    this.reason = reason;
  }

  /**
   * Why verification failed.
   *
   * @return the reason
   */
  public Reason reason() {
    return reason;
  }
}
