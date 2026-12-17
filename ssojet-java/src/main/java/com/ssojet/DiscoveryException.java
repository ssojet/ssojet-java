package com.ssojet;

/** The OpenID Connect discovery document could not be read or is invalid. */
public class DiscoveryException extends SSOJetException {
  private static final long serialVersionUID = 1L;

  /**
   * Creates the exception.
   *
   * @param message a human-readable message
   */
  public DiscoveryException(String message) {
    super("discovery_error", message, null);
  }

  /**
   * Creates the exception.
   *
   * @param message a human-readable message
   * @param cause the underlying cause
   */
  public DiscoveryException(String message, Throwable cause) {
    super("discovery_error", message, cause);
  }
}
