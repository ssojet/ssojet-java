package com.ssojet.oidc;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.get;
import static com.github.tomakehurst.wiremock.client.WireMock.okJson;
import static com.github.tomakehurst.wiremock.client.WireMock.post;
import static com.github.tomakehurst.wiremock.client.WireMock.urlPathEqualTo;

import com.fasterxml.jackson.databind.node.ObjectNode;
import com.github.tomakehurst.wiremock.junit5.WireMockExtension;
import com.nimbusds.jose.JOSEException;
import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.crypto.MACSigner;
import com.nimbusds.jose.crypto.RSASSASigner;
import com.nimbusds.jose.jwk.JWKSet;
import com.nimbusds.jose.jwk.RSAKey;
import com.nimbusds.jose.jwk.gen.RSAKeyGenerator;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;
import com.ssojet.internal.Json;
import java.net.URI;
import java.time.Instant;
import java.util.Arrays;
import java.util.Date;
import java.util.function.Consumer;

/** An in-process OpenID provider on WireMock, with freshly generated RSA keys. */
final class MockOidc {
  static final String ISSUER = "https://idp.test/";
  static final String CLIENT_ID = "client_123";
  static final String CLIENT_SECRET = "s3cret:with&reserved=chars";

  final WireMockExtension wm;
  final RSAKey key;
  final RSAKey otherKey;

  MockOidc(WireMockExtension wm) {
    this.wm = wm;
    try {
      key = new RSAKeyGenerator(2048).keyID("key-1").generate();
      otherKey = new RSAKeyGenerator(2048).keyID("key-2").generate();
    } catch (JOSEException e) {
      throw new IllegalStateException(e);
    }
  }

  String base() {
    return wm.baseUrl();
  }

  ObjectNode discoveryDoc() {
    ObjectNode doc = Json.MAPPER.createObjectNode();
    doc.put("issuer", ISSUER);
    doc.put("authorization_endpoint", base() + "/oauth2/authorize");
    doc.put("token_endpoint", base() + "/oauth2/token");
    doc.put("jwks_uri", base() + "/.well-known/jwks.json");
    doc.put("userinfo_endpoint", base() + "/userinfo");
    doc.putArray("token_endpoint_auth_methods_supported").add("client_secret_basic");
    doc.putArray("code_challenge_methods_supported").add("S256");
    return doc;
  }

  MockOidc stubDiscovery(ObjectNode doc) {
    wm.stubFor(
        get(urlPathEqualTo("/.well-known/openid-configuration"))
            .willReturn(okJson(doc.toString())));
    return this;
  }

  MockOidc stubDefault() {
    stubDiscovery(discoveryDoc());
    stubJwks(key);
    return this;
  }

  MockOidc stubJwks(RSAKey... keys) {
    JWKSet set =
        new JWKSet(
            Arrays.stream(keys).map(k -> (com.nimbusds.jose.jwk.JWK) k.toPublicJWK()).toList());
    wm.stubFor(get(urlPathEqualTo("/.well-known/jwks.json")).willReturn(okJson(set.toString())));
    return this;
  }

  void stubToken(String json) {
    wm.stubFor(post(urlPathEqualTo("/oauth2/token")).willReturn(okJson(json)));
  }

  void stubTokenStatus(int status, String json) {
    wm.stubFor(
        post(urlPathEqualTo("/oauth2/token"))
            .willReturn(
                aResponse()
                    .withStatus(status)
                    .withHeader("Content-Type", "application/json")
                    .withBody(json)));
  }

  String tokenResponse(String idToken) {
    ObjectNode n = Json.MAPPER.createObjectNode();
    n.put("access_token", "at_1");
    n.put("refresh_token", "rt_1");
    n.put("token_type", "Bearer");
    n.put("expires_in", 3600);
    if (idToken != null) {
      n.put("id_token", idToken);
    }
    return n.toString();
  }

  static JWTClaimsSet.Builder claims(String nonce) {
    Instant now = Instant.now();
    JWTClaimsSet.Builder b =
        new JWTClaimsSet.Builder()
            .issuer(ISSUER)
            .subject("user_1")
            .audience(CLIENT_ID)
            .issueTime(Date.from(now))
            .expirationTime(Date.from(now.plusSeconds(600)))
            .claim("email", "jane@example.com")
            .claim("email_verified", true)
            .claim("name", "Jane Doe");
    if (nonce != null) {
      b.claim("nonce", nonce);
    }
    return b;
  }

  String idToken(String nonce) {
    return sign(key, claims(nonce).build());
  }

  String idToken(String nonce, Consumer<JWTClaimsSet.Builder> customize) {
    JWTClaimsSet.Builder b = claims(nonce);
    customize.accept(b);
    return sign(key, b.build());
  }

  static String sign(RSAKey k, JWTClaimsSet claims) {
    try {
      SignedJWT jwt =
          new SignedJWT(
              new JWSHeader.Builder(JWSAlgorithm.RS256).keyID(k.getKeyID()).build(), claims);
      jwt.sign(new RSASSASigner(k));
      return jwt.serialize();
    } catch (JOSEException e) {
      throw new IllegalStateException(e);
    }
  }

  static String signHs256(byte[] secret, JWTClaimsSet claims) {
    try {
      SignedJWT jwt =
          new SignedJWT(new JWSHeader.Builder(JWSAlgorithm.HS256).keyID("key-1").build(), claims);
      jwt.sign(new MACSigner(secret));
      return jwt.serialize();
    } catch (JOSEException e) {
      throw new IllegalStateException(e);
    }
  }

  SSOJetClient.Builder clientBuilder() {
    return SSOJetClient.builder()
        .domain("idp.test")
        .clientId(CLIENT_ID)
        .clientSecret(CLIENT_SECRET)
        .redirectUri("https://app.example.com/auth/callback")
        .discoveryUrl(URI.create(base() + "/.well-known/openid-configuration"));
  }
}
