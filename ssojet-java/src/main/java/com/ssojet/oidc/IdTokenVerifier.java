package com.ssojet.oidc;

import com.nimbusds.jose.JOSEException;
import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.jwk.source.JWKSource;
import com.nimbusds.jose.jwk.source.JWKSourceBuilder;
import com.nimbusds.jose.proc.BadJOSEException;
import com.nimbusds.jose.proc.JWSVerificationKeySelector;
import com.nimbusds.jose.proc.SecurityContext;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;
import com.nimbusds.jwt.proc.BadJWTException;
import com.nimbusds.jwt.proc.DefaultJWTClaimsVerifier;
import com.nimbusds.jwt.proc.DefaultJWTProcessor;
import com.nimbusds.jwt.proc.ExpiredJWTException;
import com.ssojet.TokenException;
import com.ssojet.internal.Secrets;
import java.net.MalformedURLException;
import java.net.URI;
import java.net.http.HttpClient;
import java.text.ParseException;
import java.time.Clock;
import java.time.Duration;
import java.util.Date;
import java.util.Set;

/**
 * Verifies ID tokens: RS256 signature against the provider's JWKS, exact issuer, audience, required
 * {@code exp}, {@code iat} and {@code sub}, {@code nbf}, and the nonce.
 *
 * <p>The JWKS is cached. A token signed with an unknown key id causes one refetch, and refetches
 * are rate-limited, so random key ids cannot make this client hammer SSOJet.
 */
final class IdTokenVerifier {
  private final DefaultJWTProcessor<SecurityContext> processor;
  private final String issuer;
  private final String clientId;
  private final Clock clock;
  private final int clockSkewSeconds;

  IdTokenVerifier(
      URI jwksUri,
      String issuer,
      String clientId,
      HttpClient http,
      Duration timeout,
      Duration jwksCacheTtl,
      Duration jwksMinRefetchInterval,
      Duration clockSkew,
      Clock clock) {
    this.issuer = issuer;
    this.clientId = clientId;
    this.clock = clock;
    this.clockSkewSeconds = (int) clockSkew.toSeconds();
    JWKSource<SecurityContext> keys;
    try {
      keys =
          JWKSourceBuilder.<SecurityContext>create(
                  jwksUri.toURL(), new HttpClientResourceRetriever(http, timeout))
              .cache(jwksCacheTtl.toMillis(), timeout.toMillis())
              .refreshAheadCache(false)
              .rateLimited(jwksMinRefetchInterval.toMillis())
              .retrying(false)
              .outageTolerant(false)
              .build();
    } catch (MalformedURLException e) {
      throw new IllegalArgumentException("Invalid jwks_uri", e);
    }
    processor = new DefaultJWTProcessor<>();
    // RS256 only: "none", HS* and every other algorithm are refused.
    processor.setJWSKeySelector(new JWSVerificationKeySelector<>(JWSAlgorithm.RS256, keys));
    processor.setJWTClaimsSetVerifier(new ClaimsVerifier());
  }

  IdTokenClaims verify(String idToken, String expectedNonce) {
    if (idToken == null || idToken.isEmpty()) {
      throw new TokenException("ID token is missing");
    }
    SignedJWT jwt;
    try {
      // Refuses unsecured ("alg":"none") and encrypted tokens.
      jwt = SignedJWT.parse(idToken);
    } catch (ParseException e) {
      throw new TokenException("ID token is not a signed JWT", e);
    }
    JWTClaimsSet claims;
    try {
      claims = processor.process(jwt, null);
    } catch (ExpiredJWTException e) {
      throw new TokenException("The ID token has expired", e);
    } catch (BadJOSEException | JOSEException e) {
      throw new TokenException("ID token verification failed: " + e.getMessage(), e);
    }
    // Checked after the signature: claims of an unverified token are never read.
    if (expectedNonce != null
        && !Secrets.constantTimeEquals(expectedNonce, stringClaim(claims, "nonce"))) {
      throw new TokenException("ID token nonce did not match the value from the login request");
    }
    return new IdTokenClaims(claims.toJSONObject());
  }

  private static String stringClaim(JWTClaimsSet claims, String name) {
    try {
      return claims.getStringClaim(name);
    } catch (ParseException e) {
      return null;
    }
  }

  /** Exact issuer, audience contains the client, required claims, bounded clock skew. */
  private final class ClaimsVerifier extends DefaultJWTClaimsVerifier<SecurityContext> {
    ClaimsVerifier() {
      super(
          clientId, new JWTClaimsSet.Builder().issuer(issuer).build(), Set.of("sub", "exp", "iat"));
      setMaxClockSkew(clockSkewSeconds);
    }

    @Override
    protected Date currentTime() {
      return Date.from(clock.instant());
    }

    @Override
    public void verify(JWTClaimsSet claims, SecurityContext context) throws BadJWTException {
      super.verify(claims, context);
      String sub = claims.getSubject();
      if (sub == null || sub.isEmpty()) {
        throw new BadJWTException("JWT sub claim is empty");
      }
      Date iat = claims.getIssueTime();
      if (iat.toInstant().isAfter(clock.instant().plusSeconds(clockSkewSeconds))) {
        throw new BadJWTException("JWT iat claim is in the future");
      }
    }
  }
}
