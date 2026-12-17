package com.ssojet.oidc;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

/** Options of one login: where to return afterwards and extra authorization parameters. */
public final class LoginOptions {
  private final String returnTo;
  private final Map<String, String> params;

  private LoginOptions(Builder b) {
    this.returnTo = b.returnTo;
    this.params = Collections.unmodifiableMap(new LinkedHashMap<>(b.params));
  }

  /**
   * Default options: return to {@code /}, no extra parameters.
   *
   * @return the options
   */
  public static LoginOptions defaults() {
    return builder().build();
  }

  /**
   * A new builder.
   *
   * @return the builder
   */
  public static Builder builder() {
    return new Builder();
  }

  /**
   * The requested return path (sanitized later).
   *
   * @return the path, or null
   */
  public String returnTo() {
    return returnTo;
  }

  /**
   * Extra authorization request parameters.
   *
   * @return an unmodifiable map
   */
  public Map<String, String> params() {
    return params;
  }

  /** Builds {@link LoginOptions}. */
  public static final class Builder {
    private String returnTo;
    private final Map<String, String> params = new LinkedHashMap<>();

    private Builder() {}

    /**
     * Where to send the user after login. Only same-origin relative paths are kept; anything else
     * becomes {@code /}.
     *
     * @param returnTo a path such as {@code /dashboard}
     * @return this builder
     */
    public Builder returnTo(String returnTo) {
      this.returnTo = returnTo;
      return this;
    }

    /**
     * Adds an authorization request parameter, such as {@code organization} or {@code connection}.
     * The protocol parameters ({@code state}, {@code nonce}, PKCE and so on) cannot be overridden.
     *
     * @param name the parameter name
     * @param value the value
     * @return this builder
     */
    public Builder param(String name, String value) {
      params.put(name, value);
      return this;
    }

    /**
     * Pre-fills the email on the login page ({@code login_hint}).
     *
     * @param email the email
     * @return this builder
     */
    public Builder loginHint(String email) {
      return param("login_hint", email);
    }

    /**
     * Sets {@code prompt}, for example {@code login} to force re-authentication.
     *
     * @param prompt the prompt value
     * @return this builder
     */
    public Builder prompt(String prompt) {
      return param("prompt", prompt);
    }

    /**
     * Builds the options.
     *
     * @return the options
     */
    public LoginOptions build() {
      return new LoginOptions(this);
    }
  }
}
