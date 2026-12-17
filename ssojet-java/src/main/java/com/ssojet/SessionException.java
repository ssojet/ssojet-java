package com.ssojet;

/** A sealed session or transaction value is invalid, tampered with or expired. */
public class SessionException extends SSOJetException {
  private static final long serialVersionUID = 1L;

  /**
   * Creates the exception.
   *
   * @param message a human-readable message
   */
  public SessionException(String message) {
    super("session_error", message, null);
  }

  /**
   * Creates the exception.
   *
   * @param message a human-readable message
   * @param cause the underlying cause
   */
  public SessionException(String message, Throwable cause) {
    super("session_error", message, cause);
  }
}
