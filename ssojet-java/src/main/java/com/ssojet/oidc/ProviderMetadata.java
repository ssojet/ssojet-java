package com.ssojet.oidc;

import com.fasterxml.jackson.databind.JsonNode;
import com.ssojet.DiscoveryException;
import com.ssojet.internal.Json;
import java.net.URI;
import java.util.List;

/**
 * The parts of an OpenID Connect discovery document this SDK uses.
 *
 * @param issuer the issuer the document declares
 * @param authorizationEndpoint the authorization endpoint
 * @param tokenEndpoint the token endpoint
 * @param jwksUri the JSON Web Key Set
 * @param userinfoEndpoint the userinfo endpoint, or null
 * @param endSessionEndpoint the RP-initiated logout endpoint, or null (SSOJet has none today)
 * @param revocationEndpoint the token revocation endpoint, or null
 * @param tokenEndpointAuthMethods supported client authentication methods
 * @param codeChallengeMethods supported PKCE methods
 */
public record ProviderMetadata(
    String issuer,
    URI authorizationEndpoint,
    URI tokenEndpoint,
    URI jwksUri,
    URI userinfoEndpoint,
    URI endSessionEndpoint,
    URI revocationEndpoint,
    List<String> tokenEndpointAuthMethods,
    List<String> codeChallengeMethods) {

  /**
   * Validates and reads a discovery document.
   *
   * @param doc the parsed document
   * @param expectedIssuer the issuer it must declare (OIDC Discovery 4.3)
   * @param source where it was read from, for messages
   * @return the metadata
   * @throws DiscoveryException when a required field is missing or the issuer differs
   */
  static ProviderMetadata parse(JsonNode doc, String expectedIssuer, String source) {
    if (doc == null || !doc.isObject()) {
      throw new DiscoveryException("Discovery document at " + source + " is not a JSON object");
    }
    String issuer = Json.str(doc, "issuer");
    if (issuer == null) {
      throw new DiscoveryException(
          "Discovery document at " + source + " is missing required field \"issuer\"");
    }
    if (!issuer.equals(expectedIssuer)) {
      throw new DiscoveryException(
          "Discovery issuer \"" + issuer + "\" does not match expected \"" + expectedIssuer + "\"");
    }
    return new ProviderMetadata(
        issuer,
        required(doc, "authorization_endpoint", source),
        required(doc, "token_endpoint", source),
        required(doc, "jwks_uri", source),
        optional(doc, "userinfo_endpoint", source),
        optional(doc, "end_session_endpoint", source),
        optional(doc, "revocation_endpoint", source),
        Json.strings(doc, "token_endpoint_auth_methods_supported"),
        Json.strings(doc, "code_challenge_methods_supported"));
  }

  private static URI required(JsonNode doc, String field, String source) {
    URI uri = optional(doc, field, source);
    if (uri == null) {
      throw new DiscoveryException(
          "Discovery document at " + source + " is missing required field \"" + field + "\"");
    }
    return uri;
  }

  private static URI optional(JsonNode doc, String field, String source) {
    String value = Json.str(doc, field);
    if (value == null) {
      return null;
    }
    URI uri;
    try {
      uri = URI.create(value);
    } catch (IllegalArgumentException e) {
      throw new DiscoveryException(
          "Discovery document at " + source + " has an invalid \"" + field + "\"", e);
    }
    if (!com.ssojet.internal.HttpSupport.isHttpsOrLoopback(uri)) {
      throw new DiscoveryException(
          "Discovery document at " + source + ": \"" + field + "\" must use https");
    }
    return uri;
  }
}
