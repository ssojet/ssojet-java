package com.ssojet;

/** The SDK was configured or called with invalid arguments. */
public class ConfigurationException extends SSOJetException {
  private static final long serialVersionUID = 1L;

  /**
   * Creates the exception.
   *
   * @param message a human-readable message
   */
  public ConfigurationException(String message) {
    super("configuration_error", message, null);
  }

  /**
   * Creates the exception.
   *
   * @param message a human-readable message
   * @param cause the underlying cause
   */
  public ConfigurationException(String message, Throwable cause) {
    super("configuration_error", message, cause);
  }
}
