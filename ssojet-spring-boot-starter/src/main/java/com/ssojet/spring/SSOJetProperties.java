package com.ssojet.spring;

import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Configuration under {@code ssojet.*}.
 *
 * <pre>
 * ssojet.domain=acme.auth.ssojet.com
 * ssojet.client-id=${SSOJET_CLIENT_ID}
 * ssojet.client-secret=${SSOJET_CLIENT_SECRET}
 * ssojet.app-base-url=https://app.example.com
 * </pre>
 *
 * <p>Each property can also be set from the standard SSOJet environment variable through Spring's
 * relaxed binding: {@code SSOJET_DOMAIN}, {@code SSOJET_CLIENT_ID}, {@code SSOJET_CLIENT_SECRET},
 * {@code SSOJET_REDIRECT_URI}, {@code SSOJET_POST_LOGOUT_REDIRECT_URI}, {@code
 * SSOJET_MANAGEMENT_CLIENT_ID}, {@code SSOJET_MANAGEMENT_CLIENT_SECRET} and {@code
 * SSOJET_WEBHOOK_SECRET}.
 */
@ConfigurationProperties(prefix = "ssojet")
public class SSOJetProperties {
  /** Your SSOJet domain, e.g. {@code acme.auth.ssojet.com}. Enables login when set. */
  private String domain;

  /** The application's client ID. */
  private String clientId;

  /** The application's client secret. */
  private String clientSecret;

  /**
   * The public base URL of this application, including any context path, e.g. {@code
   * https://app.example.com}. The redirect URI is this plus {@link #callbackPath}. It is
   * configured, never derived from request headers, so a forged Host header cannot change it.
   */
  private String appBaseUrl;

  /**
   * The full callback URL registered in SSOJet ({@code SSOJET_REDIRECT_URI}). When unset it is
   * {@link #appBaseUrl} plus {@link #callbackPath}. Its path should be the application's context
   * path plus {@link #callbackPath}.
   */
  private String redirectUri;

  /**
   * The full URL to land on after logout ({@code SSOJET_POST_LOGOUT_REDIRECT_URI}). When unset it
   * is {@link #appBaseUrl} plus {@link #postLogoutPath}.
   */
  private String postLogoutRedirectUri;

  /** Scopes; default {@code openid profile email offline_access}. */
  private String scope;

  /** The exact token issuer, only when it is not {@code https://<domain>/}. */
  private String issuer;

  /** Clock leeway for ID token times. */
  private Duration clockSkew = Duration.ofSeconds(60);

  /**
   * Starts a login (GET). Accepts a {@code returnTo} parameter and forwards {@code connection_id},
   * {@code connection}, {@code organization}, {@code login_hint} and {@code prompt}.
   */
  private String loginPath = "/auth/login";

  /** Receives the redirect back from SSOJet (GET). */
  private String callbackPath = "/auth/callback";

  /** Ends the session (POST with a CSRF token). Accepts a {@code returnTo} parameter. */
  private String logoutPath = "/auth/logout";

  /** Where to go after logout, a path in this application. */
  private String postLogoutPath = "/";

  /** Management API client. */
  private final Management management = new Management();

  /** Webhook verification. */
  private final Webhook webhook = new Webhook();

  /**
   * The domain.
   *
   * @return the domain
   */
  public String getDomain() {
    return domain;
  }

  /**
   * Sets the domain.
   *
   * @param domain the domain
   */
  public void setDomain(String domain) {
    this.domain = domain;
  }

  /**
   * The client ID.
   *
   * @return the client ID
   */
  public String getClientId() {
    return clientId;
  }

  /**
   * Sets the client ID.
   *
   * @param clientId the client ID
   */
  public void setClientId(String clientId) {
    this.clientId = clientId;
  }

  /**
   * The client secret.
   *
   * @return the secret
   */
  public String getClientSecret() {
    return clientSecret;
  }

  /**
   * Sets the client secret.
   *
   * @param clientSecret the secret
   */
  public void setClientSecret(String clientSecret) {
    this.clientSecret = clientSecret;
  }

  /**
   * The application's base URL.
   *
   * @return the URL
   */
  public String getAppBaseUrl() {
    return appBaseUrl;
  }

  /**
   * Sets the application's base URL.
   *
   * @param appBaseUrl the URL
   */
  public void setAppBaseUrl(String appBaseUrl) {
    this.appBaseUrl = appBaseUrl;
  }

  /**
   * The redirect URI override.
   *
   * @return the URI, or null
   */
  public String getRedirectUri() {
    return redirectUri;
  }

  /**
   * Sets the redirect URI override.
   *
   * @param redirectUri the URI
   */
  public void setRedirectUri(String redirectUri) {
    this.redirectUri = redirectUri;
  }

  /**
   * The post-logout redirect URI override.
   *
   * @return the URI, or null
   */
  public String getPostLogoutRedirectUri() {
    return postLogoutRedirectUri;
  }

  /**
   * Sets the post-logout redirect URI override.
   *
   * @param postLogoutRedirectUri the URI
   */
  public void setPostLogoutRedirectUri(String postLogoutRedirectUri) {
    this.postLogoutRedirectUri = postLogoutRedirectUri;
  }

  /**
   * The scopes.
   *
   * @return the scopes
   */
  public String getScope() {
    return scope;
  }

  /**
   * Sets the scopes.
   *
   * @param scope the scopes
   */
  public void setScope(String scope) {
    this.scope = scope;
  }

  /**
   * The issuer override.
   *
   * @return the issuer
   */
  public String getIssuer() {
    return issuer;
  }

  /**
   * Sets the issuer override.
   *
   * @param issuer the issuer
   */
  public void setIssuer(String issuer) {
    this.issuer = issuer;
  }

  /**
   * The clock leeway.
   *
   * @return the leeway
   */
  public Duration getClockSkew() {
    return clockSkew;
  }

  /**
   * Sets the clock leeway.
   *
   * @param clockSkew the leeway
   */
  public void setClockSkew(Duration clockSkew) {
    this.clockSkew = clockSkew;
  }

  /**
   * The login path.
   *
   * @return the path
   */
  public String getLoginPath() {
    return loginPath;
  }

  /**
   * Sets the login path.
   *
   * @param loginPath the path
   */
  public void setLoginPath(String loginPath) {
    this.loginPath = loginPath;
  }

  /**
   * The callback path.
   *
   * @return the path
   */
  public String getCallbackPath() {
    return callbackPath;
  }

  /**
   * Sets the callback path.
   *
   * @param callbackPath the path
   */
  public void setCallbackPath(String callbackPath) {
    this.callbackPath = callbackPath;
  }

  /**
   * The logout path.
   *
   * @return the path
   */
  public String getLogoutPath() {
    return logoutPath;
  }

  /**
   * Sets the logout path.
   *
   * @param logoutPath the path
   */
  public void setLogoutPath(String logoutPath) {
    this.logoutPath = logoutPath;
  }

  /**
   * The post-logout path.
   *
   * @return the path
   */
  public String getPostLogoutPath() {
    return postLogoutPath;
  }

  /**
   * Sets the post-logout path.
   *
   * @param postLogoutPath the path
   */
  public void setPostLogoutPath(String postLogoutPath) {
    this.postLogoutPath = postLogoutPath;
  }

  /**
   * Management API settings.
   *
   * @return the settings
   */
  public Management getManagement() {
    return management;
  }

  /**
   * Webhook settings.
   *
   * @return the settings
   */
  public Webhook getWebhook() {
    return webhook;
  }

  /** Configuration under {@code ssojet.management.*}. Enables the client when the ID is set. */
  public static class Management {
    /** Client ID of a machine-to-machine application. */
    private String clientId;

    /** Its client secret. */
    private String clientSecret;

    /** API base URL; default {@code https://api.ssojet.com/api/v1}. */
    private String apiUrl;

    /** Token scope; default {@code sys_owner}. */
    private String scope = "sys_owner";

    /** Per-request timeout. */
    private Duration timeout = Duration.ofSeconds(15);

    /** Retries of rate-limited and failed idempotent requests; 0 (default) turns them off. */
    private int maxRetries;

    /**
     * The client ID.
     *
     * @return the client ID
     */
    public String getClientId() {
      return clientId;
    }

    /**
     * Sets the client ID.
     *
     * @param clientId the client ID
     */
    public void setClientId(String clientId) {
      this.clientId = clientId;
    }

    /**
     * The client secret.
     *
     * @return the secret
     */
    public String getClientSecret() {
      return clientSecret;
    }

    /**
     * Sets the client secret.
     *
     * @param clientSecret the secret
     */
    public void setClientSecret(String clientSecret) {
      this.clientSecret = clientSecret;
    }

    /**
     * The API base URL.
     *
     * @return the URL
     */
    public String getApiUrl() {
      return apiUrl;
    }

    /**
     * Sets the API base URL.
     *
     * @param apiUrl the URL
     */
    public void setApiUrl(String apiUrl) {
      this.apiUrl = apiUrl;
    }

    /**
     * The token scope.
     *
     * @return the scope
     */
    public String getScope() {
      return scope;
    }

    /**
     * Sets the token scope.
     *
     * @param scope the scope
     */
    public void setScope(String scope) {
      this.scope = scope;
    }

    /**
     * The timeout.
     *
     * @return the timeout
     */
    public Duration getTimeout() {
      return timeout;
    }

    /**
     * Sets the timeout.
     *
     * @param timeout the timeout
     */
    public void setTimeout(Duration timeout) {
      this.timeout = timeout;
    }

    /**
     * The retry count.
     *
     * @return the count
     */
    public int getMaxRetries() {
      return maxRetries;
    }

    /**
     * Sets the retry count.
     *
     * @param maxRetries the count
     */
    public void setMaxRetries(int maxRetries) {
      this.maxRetries = maxRetries;
    }
  }

  /** Configuration under {@code ssojet.webhook.*}. Enables the verifier when the secret is set. */
  public static class Webhook {
    /** The endpoint's signing secret. */
    private String secret;

    /** Maximum age of a delivery. */
    private Duration tolerance = Duration.ofMinutes(5);

    /**
     * The secret.
     *
     * @return the secret
     */
    public String getSecret() {
      return secret;
    }

    /**
     * Sets the secret.
     *
     * @param secret the secret
     */
    public void setSecret(String secret) {
      this.secret = secret;
    }

    /**
     * The tolerance.
     *
     * @return the tolerance
     */
    public Duration getTolerance() {
      return tolerance;
    }

    /**
     * Sets the tolerance.
     *
     * @param tolerance the tolerance
     */
    public void setTolerance(Duration tolerance) {
      this.tolerance = tolerance;
    }
  }
}
