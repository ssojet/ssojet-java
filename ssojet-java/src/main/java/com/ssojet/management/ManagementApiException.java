package com.ssojet.management;

import com.ssojet.SSOJetException;

/**
 * A Management API request failed. {@link #status()} is the HTTP status (0 when the API could not
 * be reached); {@link #code()} is SSOJet's {@code error} key or one of {@code network_error},
 * {@code rate_limited}, {@code last_owner}, {@code unexpected_response}. It never carries request
 * headers, the access token or the client secret.
 */
public final class ManagementApiException extends SSOJetException {
  private static final long serialVersionUID = 1L;

  private final int status;
  private final Integer errorCode;
  private final String errorDescription;

  ManagementApiException(
      int status,
      String code,
      String message,
      Integer errorCode,
      String errorDescription,
      Throwable cause) {
    super(code, message, cause);
    this.status = status;
    this.errorCode = errorCode;
    this.errorDescription = errorDescription;
  }

  /**
   * The HTTP status, or 0 when the API could not be reached.
   *
   * @return the status
   */
  public int status() {
    return status;
  }

  /**
   * SSOJet's numeric {@code error_code}.
   *
   * @return the code, or null
   */
  public Integer errorCode() {
    return errorCode;
  }

  /**
   * SSOJet's {@code error_description}.
   *
   * @return the description, or null
   */
  public String errorDescription() {
    return errorDescription;
  }

  /**
   * Whether this is a rate limit (HTTP 429, or SSOJet's 401 with error code 1030).
   *
   * @return true when rate-limited
   */
  public boolean isRateLimited() {
    return "rate_limited".equals(code()) || status == 429;
  }
}
