package com.ssojet;

/**
 * Base class of every exception thrown by the SSOJet SDK. Messages never contain client secrets,
 * tokens or signing secrets.
 */
public class SSOJetException extends RuntimeException {
  private static final long serialVersionUID = 1L;

  private final String code;

  /**
   * Creates an exception.
   *
   * @param code a stable, machine-readable error code
   * @param message a human-readable message
   * @param cause the underlying cause, or null
   */
  public SSOJetException(String code, String message, Throwable cause) {
    super(message, cause);
    this.code = code;
  }

  /**
   * A stable, machine-readable code, for example {@code token_error}.
   *
   * @return the error code
   */
  public String code() {
    return code;
  }
}
