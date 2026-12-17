package com.ssojet;

/** A token request failed, or a token did not pass verification. */
public class TokenException extends SSOJetException {
  private static final long serialVersionUID = 1L;

  /**
   * Creates the exception.
   *
   * @param message a human-readable message
   */
  public TokenException(String message) {
    super("token_error", message, null);
  }

  /**
   * Creates the exception.
   *
   * @param message a human-readable message
   * @param cause the underlying cause
   */
  public TokenException(String message, Throwable cause) {
    super("token_error", message, cause);
  }
}
