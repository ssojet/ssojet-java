package com.ssojet;

/**
 * The redirect back from SSOJet is invalid, forged or expired. Its message may echo the error sent
 * by the identity provider: encode it before showing it to a user.
 */
public class CallbackException extends SSOJetException {
  private static final long serialVersionUID = 1L;

  /**
   * Creates the exception.
   *
   * @param message a human-readable message
   */
  public CallbackException(String message) {
    super("callback_error", message, null);
  }

  /**
   * Creates the exception.
   *
   * @param message a human-readable message
   * @param cause the underlying cause
   */
  public CallbackException(String message, Throwable cause) {
    super("callback_error", message, cause);
  }
}
