package com.ssojet.spring;

import static com.github.tomakehurst.wiremock.client.WireMock.get;
import static com.github.tomakehurst.wiremock.client.WireMock.okJson;
import static com.github.tomakehurst.wiremock.client.WireMock.post;
import static com.github.tomakehurst.wiremock.client.WireMock.urlPathEqualTo;

import com.github.tomakehurst.wiremock.WireMockServer;
import com.nimbusds.jose.JOSEException;
import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.crypto.RSASSASigner;
import com.nimbusds.jose.jwk.JWKSet;
import com.nimbusds.jose.jwk.RSAKey;
import com.nimbusds.jose.jwk.gen.RSAKeyGenerator;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;
import com.ssojet.oidc.SSOJetClient;
import java.net.URI;
import java.time.Instant;
import java.util.Date;

/** An in-process identity provider on WireMock with a fresh RSA key. */
final class TestIdp {
  static final String ISSUER = "https://idp.test/";
  static final String CLIENT_ID = "client_123";

  final WireMockServer server;
  final RSAKey key;

  TestIdp(WireMockServer server) {
    this.server = server;
    try {
      key = new RSAKeyGenerator(2048).keyID("k1").generate();
    } catch (JOSEException e) {
      throw new IllegalStateException(e);
    }
  }

  void stubDiscovery(String extra) {
    String base = server.baseUrl();
    server.stubFor(
        get(urlPathEqualTo("/.well-known/openid-configuration"))
            .willReturn(
                okJson(
                    "{\"issuer\":\""
                        + ISSUER
                        + "\",\"authorization_endpoint\":\""
                        + base
                        + "/authorize\",\"token_endpoint\":\""
                        + base
                        + "/token\",\"jwks_uri\":\""
                        + base
                        + "/jwks\""
                        + extra
                        + "}")));
    server.stubFor(
        get(urlPathEqualTo("/jwks")).willReturn(okJson(new JWKSet(key.toPublicJWK()).toString())));
  }

  void stubTokens(String nonce, int expiresIn) {
    server.stubFor(
        post(urlPathEqualTo("/token"))
            .willReturn(
                okJson(
                    "{\"access_token\":\"at_1\",\"refresh_token\":\"rt_1\",\"expires_in\":"
                        + expiresIn
                        + ",\"id_token\":\""
                        + idToken(nonce)
                        + "\"}")));
  }

  String idToken(String nonce) {
    Instant now = Instant.now();
    JWTClaimsSet.Builder claims =
        new JWTClaimsSet.Builder()
            .issuer(ISSUER)
            .subject("user_1")
            .audience(CLIENT_ID)
            .issueTime(Date.from(now))
            .expirationTime(Date.from(now.plusSeconds(600)))
            .claim("email", "jane@example.com")
            .claim("name", "Jane");
    if (nonce != null) {
      claims.claim("nonce", nonce);
    }
    try {
      SignedJWT jwt =
          new SignedJWT(
              new JWSHeader.Builder(JWSAlgorithm.RS256).keyID("k1").build(), claims.build());
      jwt.sign(new RSASSASigner(key));
      return jwt.serialize();
    } catch (JOSEException e) {
      throw new IllegalStateException(e);
    }
  }

  SSOJetClient client(String appBaseUrl) {
    return SSOJetClient.builder()
        .domain("idp.test")
        .clientId(CLIENT_ID)
        .clientSecret("secret")
        .redirectUri(appBaseUrl + "/auth/callback")
        .discoveryUrl(URI.create(server.baseUrl() + "/.well-known/openid-configuration"))
        .build();
  }
}
