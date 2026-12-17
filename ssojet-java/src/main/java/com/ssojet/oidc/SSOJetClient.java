package com.ssojet.oidc;

import com.fasterxml.jackson.databind.JsonNode;
import com.ssojet.CallbackException;
import com.ssojet.ConfigurationException;
import com.ssojet.DiscoveryException;
import com.ssojet.TokenException;
import com.ssojet.internal.HttpSupport;
import com.ssojet.internal.Json;
import com.ssojet.internal.Secrets;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.StringJoiner;

/**
 * OpenID Connect login against SSOJet: the authorization code flow with PKCE (S256), state and
 * nonce, ID token verification, refresh and userinfo.
 *
 * <p>Thread-safe; create one per application and reuse it. The discovery document is read lazily on
 * first use, cached, and re-read after {@link Builder#discoveryCacheTtl}.
 *
 * <pre>{@code
 * SSOJetClient client = SSOJetClient.builder()
 *     .domain("acme.auth.ssojet.com")
 *     .clientId(System.getenv("SSOJET_CLIENT_ID"))
 *     .clientSecret(System.getenv("SSOJET_CLIENT_SECRET"))
 *     .redirectUri("https://app.example.com/auth/callback")
 *     .build();
 *
 * LoginRequest login = client.startLogin(LoginOptions.builder().returnTo("/dashboard").build());
 * // keep login.transaction() server side, redirect to login.authorizationUrl()
 *
 * CallbackResult result = client.handleCallback(CallbackParams.fromParameterMap(params), tx);
 * }</pre>
 */
public final class SSOJetClient {
  /** Default scopes. {@code offline_access} asks for a refresh token. */
  public static final String DEFAULT_SCOPE = "openid profile email offline_access";

  /** How long a login may take between the redirect and the callback. */
  public static final Duration TRANSACTION_TTL = Duration.ofMinutes(10);

  private static final Duration MAX_CLOCK_SKEW = Duration.ofMinutes(5);
  private static final Set<String> RESERVED_PARAMS =
      Set.of(
          "response_type",
          "client_id",
          "redirect_uri",
          "scope",
          "state",
          "nonce",
          "code_challenge",
          "code_challenge_method");

  private final String domain;
  private final String clientId;
  private final String clientSecret;
  private final URI redirectUri;
  private final String scope;
  private final String issuer;
  private final String discoveryIssuer;
  private final URI discoveryUrl;
  private final Duration clockSkew;
  private final Duration requestTimeout;
  private final Duration discoveryCacheTtl;
  private final Duration jwksCacheTtl;
  private final Duration jwksMinRefetchInterval;
  private final Map<String, String> authorizationParams;
  private final HttpClient http;
  private final Clock clock;

  private final Object discoveryLock = new Object();
  private volatile Discovered discovered;

  private record Discovered(ProviderMetadata metadata, IdTokenVerifier verifier, Instant at) {}

  private SSOJetClient(Builder b) {
    if (b.domain == null || b.domain.isBlank()) {
      throw new ConfigurationException("domain is required");
    }
    String d = b.domain.trim().replaceFirst("^(?i)https?://", "");
    while (d.endsWith("/")) {
      d = d.substring(0, d.length() - 1);
    }
    if (d.isEmpty() || d.contains("/") || d.contains("?") || d.contains("#") || d.contains("@")) {
      throw new ConfigurationException("domain must be a host name, e.g. acme.auth.ssojet.com");
    }
    this.domain = d.toLowerCase(Locale.ROOT);
    this.clientId = required(b.clientId, "clientId");
    this.clientSecret = required(b.clientSecret, "clientSecret");
    if (b.redirectUri == null) {
      throw new ConfigurationException("redirectUri is required");
    }
    if (!b.redirectUri.isAbsolute()
        || !HttpSupport.isHttpsOrLoopback(b.redirectUri)
        || b.redirectUri.getRawFragment() != null) {
      throw new ConfigurationException(
          "redirectUri must be an absolute https URL without a fragment (http only on localhost)");
    }
    this.redirectUri = b.redirectUri;
    this.scope = b.scope == null ? DEFAULT_SCOPE : b.scope.trim();
    if (!Set.of(this.scope.split("\\s+")).contains("openid")) {
      throw new ConfigurationException("scope must include openid");
    }
    if (b.clockSkew.isNegative() || b.clockSkew.compareTo(MAX_CLOCK_SKEW) > 0) {
      throw new ConfigurationException("clockSkew must be between 0 and 5 minutes");
    }
    this.clockSkew = b.clockSkew;
    this.requestTimeout = positive(b.requestTimeout, "requestTimeout");
    this.discoveryCacheTtl = positive(b.discoveryCacheTtl, "discoveryCacheTtl");
    this.jwksCacheTtl = positive(b.jwksCacheTtl, "jwksCacheTtl");
    this.jwksMinRefetchInterval = positive(b.jwksMinRefetchInterval, "jwksMinRefetchInterval");
    for (String k : b.authorizationParams.keySet()) {
      checkNotReserved(k);
    }
    this.authorizationParams = Map.copyOf(b.authorizationParams);
    this.http = b.httpClient != null ? b.httpClient : HttpSupport.newClient(requestTimeout);
    this.clock = b.clock;

    String root = "https://" + this.domain + "/";
    String[] resolved = resolveIssuer(root, b.issuer);
    this.issuer = resolved[0];
    this.discoveryIssuer = resolved[1];
    this.discoveryUrl =
        b.discoveryUrl != null
            ? b.discoveryUrl
            : URI.create(discoveryIssuer + ".well-known/openid-configuration");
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
   * The configured redirect URI.
   *
   * @return the redirect URI
   */
  public URI redirectUri() {
    return redirectUri;
  }

  /**
   * The {@code iss} every ID token must carry.
   *
   * @return the issuer
   */
  public String issuer() {
    return issuer;
  }

  /**
   * The client ID.
   *
   * @return the client ID
   */
  public String clientId() {
    return clientId;
  }

  /**
   * The provider metadata, read from discovery (cached).
   *
   * @return the metadata
   * @throws DiscoveryException when discovery fails and nothing is cached
   */
  public ProviderMetadata metadata() {
    return discovered().metadata();
  }

  /**
   * Starts a login with default options.
   *
   * @return the authorization URL and the transaction to keep
   */
  public LoginRequest startLogin() {
    return startLogin(LoginOptions.defaults());
  }

  /**
   * Starts a login: creates a fresh state, nonce and PKCE verifier and builds the authorization
   * URL. Keep the returned transaction server side (or sealed in a cookie) until the callback.
   *
   * @param options the login options
   * @return the authorization URL and the transaction to keep
   * @throws ConfigurationException when an option overrides a protocol parameter
   */
  public LoginRequest startLogin(LoginOptions options) {
    Objects.requireNonNull(options, "options");
    Map<String, String> extra = new LinkedHashMap<>(authorizationParams);
    options
        .params()
        .forEach(
            (k, v) -> {
              checkNotReserved(k);
              extra.put(k, v);
            });
    ProviderMetadata meta = metadata();
    String verifier = Pkce.newVerifier();
    LoginTransaction tx =
        new LoginTransaction(
            Secrets.randomToken(),
            Secrets.randomToken(),
            verifier,
            options.returnTo(),
            clock.instant());

    Map<String, String> q = new LinkedHashMap<>();
    q.put("response_type", "code");
    q.put("client_id", clientId);
    q.put("redirect_uri", redirectUri.toString());
    q.put("scope", scope);
    q.put("state", tx.state());
    q.put("nonce", tx.nonce());
    q.put("code_challenge", Pkce.challenge(verifier));
    q.put("code_challenge_method", "S256");
    q.putAll(extra);
    return new LoginRequest(withQuery(meta.authorizationEndpoint(), q), tx);
  }

  /**
   * Completes a login: checks the callback against the transaction, exchanges the code and verifies
   * the ID token. Discard the transaction afterwards, whatever the outcome.
   *
   * @param params the callback's query parameters
   * @param transaction the transaction from {@link #startLogin}, or null if none was found
   * @return the tokens, verified claims and the path to return to
   * @throws CallbackException when the callback is an error, forged, or expired
   * @throws TokenException when the code exchange or ID token verification fails
   */
  public CallbackResult handleCallback(CallbackParams params, LoginTransaction transaction) {
    Objects.requireNonNull(params, "params");
    if (params.error() != null) {
      String detail = params.errorDescription() != null ? ": " + params.errorDescription() : "";
      throw new CallbackException(
          "The identity provider returned \"" + params.error() + "\"" + detail);
    }
    if (transaction == null) {
      throw new CallbackException(
          "No login transaction was found. The login may have expired or cookies may be blocked.");
    }
    if (clock.instant().isAfter(transaction.createdAt().plus(TRANSACTION_TTL))) {
      throw new CallbackException("The login transaction has expired; start the login again");
    }
    // CSRF check before any network call.
    if (!Secrets.constantTimeEquals(transaction.state(), params.state())) {
      throw new CallbackException(
          "State parameter did not match the login request; the callback may be forged");
    }
    if (params.code() == null || params.code().isEmpty()) {
      throw new CallbackException("The callback did not include an authorization code");
    }

    Map<String, String> form = new LinkedHashMap<>();
    form.put("grant_type", "authorization_code");
    form.put("code", params.code());
    form.put("redirect_uri", redirectUri.toString());
    form.put("code_verifier", transaction.codeVerifier());
    TokenSet tokens = tokenRequest(form, null);
    if (tokens.idToken() == null) {
      throw new TokenException(
          "Token response did not include an id_token. Ensure the openid scope is granted.");
    }
    IdTokenClaims claims = verifyIdToken(tokens.idToken(), transaction.nonce());
    return new CallbackResult(tokens, claims, transaction.returnTo());
  }

  /**
   * Verifies an ID token issued to this client.
   *
   * @param idToken the compact JWT
   * @param expectedNonce the nonce it must carry, or null to skip the nonce check (refresh)
   * @return the verified claims
   * @throws TokenException when verification fails
   */
  public IdTokenClaims verifyIdToken(String idToken, String expectedNonce) {
    return discovered().verifier().verify(idToken, expectedNonce);
  }

  /**
   * Gets new tokens with a refresh token. A returned ID token is verified and must name {@code
   * expectedSubject} when that is given. When SSOJet does not rotate the refresh token, the old one
   * is kept in the result.
   *
   * @param refreshToken the refresh token
   * @param expectedSubject the user the tokens must belong to, or null
   * @return the new tokens
   * @throws TokenException when the refresh fails
   */
  public TokenSet refresh(String refreshToken, String expectedSubject) {
    if (refreshToken == null || refreshToken.isEmpty()) {
      throw new TokenException(
          "No refresh token is available. Request the offline_access scope to enable refresh.");
    }
    Map<String, String> form = new LinkedHashMap<>();
    form.put("grant_type", "refresh_token");
    form.put("refresh_token", refreshToken);
    TokenSet tokens = tokenRequest(form, refreshToken);
    if (tokens.idToken() != null) {
      IdTokenClaims claims = verifyIdToken(tokens.idToken(), null);
      if (expectedSubject != null && !expectedSubject.equals(claims.subject())) {
        throw new TokenException("The refreshed ID token belongs to a different user");
      }
    }
    return tokens;
  }

  /**
   * Calls the userinfo endpoint. When you also hold an ID token, check that both subjects match.
   *
   * @param accessToken the user's access token
   * @return the user's claims
   * @throws TokenException when the endpoint refuses the token or answers badly
   */
  public UserInfo userInfo(String accessToken) {
    if (accessToken == null || accessToken.isEmpty()) {
      throw new TokenException("An access token is required");
    }
    ProviderMetadata meta = metadata();
    if (meta.userinfoEndpoint() == null) {
      throw new DiscoveryException("The provider has no userinfo_endpoint");
    }
    HttpRequest req =
        HttpRequest.newBuilder(meta.userinfoEndpoint())
            .timeout(requestTimeout)
            .header("Authorization", "Bearer " + accessToken)
            .header("Accept", "application/json")
            .header("User-Agent", HttpSupport.USER_AGENT)
            .GET()
            .build();
    HttpSupport.Response res = send(req, "userinfo");
    if (!res.ok()) {
      throw new TokenException("Userinfo request failed with HTTP " + res.status());
    }
    JsonNode body = Json.parseLenient(res.body());
    String sub = Json.str(body, "sub");
    if (!body.isObject() || sub == null) {
      throw new TokenException("Userinfo response has no sub");
    }
    return new UserInfo(
        sub,
        Json.str(body, "email"),
        Json.isTrue(body, "email_verified"),
        Json.str(body, "name"),
        Json.toMap(body));
  }

  /**
   * The provider's RP-initiated logout URL, when its discovery document advertises an {@code
   * end_session_endpoint}. SSOJet does not today, so this is normally empty and logout only ends
   * the local session. Because it reads discovery at runtime, it starts working once SSOJet adds
   * the endpoint.
   *
   * @param postLogoutRedirectUri where SSOJet should send the user back (registered with SSOJet),
   *     or null
   * @param idTokenHint the user's last ID token, or null
   * @return the logout URL, or empty
   */
  public Optional<URI> logoutUrl(URI postLogoutRedirectUri, String idTokenHint) {
    URI endpoint = metadata().endSessionEndpoint();
    if (endpoint == null) {
      return Optional.empty();
    }
    Map<String, String> q = new LinkedHashMap<>();
    q.put("client_id", clientId);
    if (postLogoutRedirectUri != null) {
      q.put("post_logout_redirect_uri", postLogoutRedirectUri.toString());
    }
    if (idTokenHint != null && !idTokenHint.isEmpty()) {
      q.put("id_token_hint", idTokenHint);
    }
    return Optional.of(withQuery(endpoint, q));
  }

  /**
   * Revokes a refresh or access token (RFC 7009) when the provider advertises a {@code
   * revocation_endpoint}.
   *
   * @param token the token
   * @param tokenTypeHint {@code refresh_token}, {@code access_token}, or null
   * @return true when revoked, false when the provider has no revocation endpoint
   * @throws TokenException when the provider refuses the request
   */
  public boolean revokeToken(String token, String tokenTypeHint) {
    URI endpoint = metadata().revocationEndpoint();
    if (endpoint == null) {
      return false;
    }
    Map<String, String> form = new LinkedHashMap<>();
    form.put("token", Objects.requireNonNull(token, "token"));
    form.put("token_type_hint", tokenTypeHint);
    HttpSupport.Response res = send(clientAuthenticated(endpoint, form), "revocation");
    if (!res.ok()) {
      throw tokenError(res, "Token revocation");
    }
    return true;
  }

  // ---------------------------------------------------------------- plumbing

  private TokenSet tokenRequest(Map<String, String> form, String previousRefreshToken) {
    HttpSupport.Response res = send(clientAuthenticated(metadata().tokenEndpoint(), form), "token");
    JsonNode body = Json.parseLenient(res.body());
    if (!res.ok() || Json.str(body, "error") != null) {
      throw tokenError(res, "Token request");
    }
    String accessToken = Json.str(body, "access_token");
    if (accessToken == null) {
      throw new TokenException("Token endpoint response did not include an access_token");
    }
    long expiresIn = Json.num(body, "expires_in");
    String refreshToken = Json.str(body, "refresh_token");
    return new TokenSet(
        accessToken,
        refreshToken != null ? refreshToken : previousRefreshToken,
        Json.str(body, "id_token"),
        Optional.ofNullable(Json.str(body, "token_type")).orElse("Bearer"),
        Json.str(body, "scope"),
        clock.instant().plusSeconds(expiresIn > 0 ? expiresIn : 3600));
  }

  /**
   * client_secret_post when the provider offers it, else client_secret_basic with the credentials
   * form-encoded first (RFC 6749 2.3.1).
   */
  private HttpRequest clientAuthenticated(URI endpoint, Map<String, String> fields) {
    Map<String, String> form = new LinkedHashMap<>(fields);
    HttpRequest.Builder req =
        HttpRequest.newBuilder(endpoint)
            .timeout(requestTimeout)
            .header("Content-Type", "application/x-www-form-urlencoded")
            .header("Accept", "application/json")
            .header("User-Agent", HttpSupport.USER_AGENT);
    if (metadata().tokenEndpointAuthMethods().contains("client_secret_post")) {
      form.put("client_id", clientId);
      form.put("client_secret", clientSecret);
    } else {
      String credentials = HttpSupport.encode(clientId) + ":" + HttpSupport.encode(clientSecret);
      req.header(
          "Authorization",
          "Basic "
              + Base64.getEncoder().encodeToString(credentials.getBytes(StandardCharsets.UTF_8)));
      form.put("client_id", clientId);
    }
    return req.POST(HttpRequest.BodyPublishers.ofString(HttpSupport.form(form))).build();
  }

  private static TokenException tokenError(HttpSupport.Response res, String what) {
    JsonNode body = Json.parseLenient(res.body());
    String error = Json.str(body, "error");
    String description = Json.str(body, "error_description");
    String detail = description != null ? ": " + description : "";
    return new TokenException(
        what
            + " failed with "
            + (error != null ? "\"" + error + "\"" : "HTTP " + res.status())
            + detail);
  }

  private HttpSupport.Response send(HttpRequest request, String what) {
    try {
      return HttpSupport.send(http, request);
    } catch (IOException e) {
      throw new TokenException("Could not reach the " + what + " endpoint", e);
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
      throw new TokenException("Interrupted while calling the " + what + " endpoint", e);
    }
  }

  private Discovered discovered() {
    Discovered current = discovered;
    if (current != null && current.at().plus(discoveryCacheTtl).isAfter(clock.instant())) {
      return current;
    }
    synchronized (discoveryLock) {
      current = discovered;
      if (current != null && current.at().plus(discoveryCacheTtl).isAfter(clock.instant())) {
        return current;
      }
      ProviderMetadata meta;
      try {
        meta = fetchMetadata();
      } catch (DiscoveryException e) {
        if (current != null) {
          // Keep serving the last good document; retry after another TTL.
          discovered = new Discovered(current.metadata(), current.verifier(), clock.instant());
          return discovered;
        }
        throw e;
      }
      IdTokenVerifier verifier =
          current != null && current.metadata().jwksUri().equals(meta.jwksUri())
              ? current.verifier()
              : new IdTokenVerifier(
                  meta.jwksUri(),
                  issuer,
                  clientId,
                  http,
                  requestTimeout,
                  jwksCacheTtl,
                  jwksMinRefetchInterval,
                  clockSkew,
                  clock);
      discovered = new Discovered(meta, verifier, clock.instant());
      return discovered;
    }
  }

  private ProviderMetadata fetchMetadata() {
    HttpRequest req =
        HttpRequest.newBuilder(discoveryUrl)
            .timeout(requestTimeout)
            .header("Accept", "application/json")
            .header("User-Agent", HttpSupport.USER_AGENT)
            .GET()
            .build();
    HttpSupport.Response res;
    try {
      res = HttpSupport.send(http, req);
    } catch (IOException e) {
      throw new DiscoveryException("Could not reach the discovery document at " + discoveryUrl, e);
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
      throw new DiscoveryException("Interrupted while reading discovery", e);
    }
    if (!res.ok()) {
      throw new DiscoveryException(
          "Discovery request to " + discoveryUrl + " failed with HTTP " + res.status());
    }
    JsonNode doc = Json.parseLenient(res.body());
    return ProviderMetadata.parse(doc, discoveryIssuer, discoveryUrl.toString());
  }

  private static URI withQuery(URI base, Map<String, String> params) {
    StringJoiner q = new StringJoiner("&");
    params.forEach((k, v) -> q.add(HttpSupport.encode(k) + "=" + HttpSupport.encode(v)));
    String s = base.toString();
    int hash = s.indexOf('#');
    if (hash >= 0) {
      s = s.substring(0, hash);
    }
    return URI.create(s + (s.contains("?") ? "&" : "?") + q);
  }

  private static void checkNotReserved(String name) {
    if (RESERVED_PARAMS.contains(name)) {
      throw new ConfigurationException(
          "Authorization parameters may not override the reserved OIDC parameter \"" + name + "\"");
    }
  }

  /**
   * Default: issuer and discovery are both {@code https://<domain>/}. An issuer on the same host
   * (e.g. {@code https://<domain>/v1/}) has discovery under it. Any other value is a custom token
   * issuer: discovery stays on the domain and only the tokens' {@code iss} is checked against it.
   */
  private String[] resolveIssuer(String root, String configured) {
    if (configured == null) {
      return new String[] {root, root};
    }
    String value = configured.trim();
    if (value.isEmpty()) {
      throw new ConfigurationException("issuer must not be empty when set");
    }
    URI uri;
    try {
      uri = URI.create(value);
    } catch (IllegalArgumentException e) {
      return new String[] {value, root};
    }
    if (uri.getHost() != null && uri.getHost().equalsIgnoreCase(domain)) {
      if (!"https".equalsIgnoreCase(uri.getScheme())) {
        throw new ConfigurationException("issuer on the SSOJet domain must use https");
      }
      if (uri.getRawQuery() != null || uri.getRawFragment() != null) {
        throw new ConfigurationException("issuer must not contain a query or fragment");
      }
      String path = uri.getRawPath() == null ? "" : uri.getRawPath();
      while (path.endsWith("/")) {
        path = path.substring(0, path.length() - 1);
      }
      String withSlash = "https://" + uri.getRawAuthority() + path + "/";
      return new String[] {withSlash, withSlash};
    }
    return new String[] {value, root};
  }

  private static String required(String value, String name) {
    if (value == null || value.isBlank()) {
      throw new ConfigurationException(name + " is required");
    }
    return value.trim();
  }

  private static Duration positive(Duration value, String name) {
    if (value == null || value.isZero() || value.isNegative()) {
      throw new ConfigurationException(name + " must be positive");
    }
    return value;
  }

  @Override
  public String toString() {
    return "SSOJetClient[domain="
        + domain
        + ", clientId="
        + clientId
        + ", clientSecret=[redacted]]";
  }

  /** Builds an {@link SSOJetClient}. */
  public static final class Builder {
    private String domain;
    private String clientId;
    private String clientSecret;
    private URI redirectUri;
    private String scope;
    private String issuer;
    private URI discoveryUrl;
    private Duration clockSkew = Duration.ofSeconds(60);
    private Duration requestTimeout = Duration.ofSeconds(10);
    private Duration discoveryCacheTtl = Duration.ofHours(1);
    private Duration jwksCacheTtl = Duration.ofMinutes(10);
    private Duration jwksMinRefetchInterval = Duration.ofSeconds(30);
    private final Map<String, String> authorizationParams = new LinkedHashMap<>();
    private HttpClient httpClient;
    private Clock clock = Clock.systemUTC();

    private Builder() {}

    /**
     * Your SSOJet domain, e.g. {@code acme.auth.ssojet.com}. Required.
     *
     * @param domain the host name; a leading {@code https://} is tolerated
     * @return this builder
     */
    public Builder domain(String domain) {
      this.domain = domain;
      return this;
    }

    /**
     * The application's client ID. Required.
     *
     * @param clientId the client ID
     * @return this builder
     */
    public Builder clientId(String clientId) {
      this.clientId = clientId;
      return this;
    }

    /**
     * The application's client secret. Required. Never logged or put in error messages.
     *
     * @param clientSecret the secret
     * @return this builder
     */
    public Builder clientSecret(String clientSecret) {
      this.clientSecret = clientSecret;
      return this;
    }

    /**
     * The callback URL registered with SSOJet. Required; https, or http on localhost.
     *
     * @param redirectUri the redirect URI
     * @return this builder
     */
    public Builder redirectUri(String redirectUri) {
      try {
        this.redirectUri = URI.create(redirectUri);
      } catch (IllegalArgumentException | NullPointerException e) {
        throw new ConfigurationException("redirectUri is not a valid URL", e);
      }
      return this;
    }

    /**
     * Scopes, space-separated; must include {@code openid}. Default {@value
     * SSOJetClient#DEFAULT_SCOPE}.
     *
     * @param scope the scopes
     * @return this builder
     */
    public Builder scope(String scope) {
      this.scope = scope;
      return this;
    }

    /**
     * The exact {@code iss} of your tokens, when it is not {@code https://<domain>/}: an issuer
     * with a path on the domain (e.g. {@code https://<domain>/v1/}) or a custom token issuer.
     *
     * @param issuer the issuer
     * @return this builder
     */
    public Builder issuer(String issuer) {
      this.issuer = issuer;
      return this;
    }

    /**
     * Overrides where the discovery document is read from. For tests and private deployments.
     *
     * @param discoveryUrl the discovery URL
     * @return this builder
     */
    public Builder discoveryUrl(URI discoveryUrl) {
      this.discoveryUrl = discoveryUrl;
      return this;
    }

    /**
     * Clock leeway for {@code exp}, {@code nbf} and {@code iat}. Default 60 s, at most 5 min.
     *
     * @param clockSkew the leeway
     * @return this builder
     */
    public Builder clockSkew(Duration clockSkew) {
      this.clockSkew = Objects.requireNonNull(clockSkew, "clockSkew");
      return this;
    }

    /**
     * Timeout of each HTTP request. Default 10 s.
     *
     * @param requestTimeout the timeout
     * @return this builder
     */
    public Builder requestTimeout(Duration requestTimeout) {
      this.requestTimeout = requestTimeout;
      return this;
    }

    /**
     * How long the discovery document is cached. Default 1 hour.
     *
     * @param ttl the cache lifetime
     * @return this builder
     */
    public Builder discoveryCacheTtl(Duration ttl) {
      this.discoveryCacheTtl = ttl;
      return this;
    }

    /**
     * How long signing keys are cached. Default 10 minutes; a withdrawn key stops being trusted
     * after this.
     *
     * @param ttl the cache lifetime
     * @return this builder
     */
    public Builder jwksCacheTtl(Duration ttl) {
      this.jwksCacheTtl = ttl;
      return this;
    }

    /**
     * Minimum interval between JWKS fetches caused by unknown key IDs. Default 30 s. Lowering it
     * lets forged tokens with random key IDs cause more requests to SSOJet.
     *
     * @param interval the interval
     * @return this builder
     */
    public Builder jwksMinRefetchInterval(Duration interval) {
      this.jwksMinRefetchInterval = interval;
      return this;
    }

    /**
     * An authorization parameter added to every login.
     *
     * @param name the parameter name
     * @param value the value
     * @return this builder
     */
    public Builder authorizationParam(String name, String value) {
      authorizationParams.put(name, value);
      return this;
    }

    /**
     * The HTTP client to use. Default: a new client that does not follow redirects.
     *
     * @param httpClient the client
     * @return this builder
     */
    public Builder httpClient(HttpClient httpClient) {
      this.httpClient = httpClient;
      return this;
    }

    /**
     * The clock. For tests.
     *
     * @param clock the clock
     * @return this builder
     */
    public Builder clock(Clock clock) {
      this.clock = Objects.requireNonNull(clock, "clock");
      return this;
    }

    /**
     * Builds the client. No network call is made until first use.
     *
     * @return the client
     * @throws ConfigurationException when the configuration is invalid
     */
    public SSOJetClient build() {
      return new SSOJetClient(this);
    }
  }
}
