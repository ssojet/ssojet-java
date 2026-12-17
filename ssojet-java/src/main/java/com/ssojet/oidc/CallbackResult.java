package com.ssojet.oidc;

/**
 * A completed login.
 *
 * @param tokens the tokens
 * @param claims the verified ID token claims
 * @param returnTo the same-origin path to redirect to
 */
public record CallbackResult(TokenSet tokens, IdTokenClaims claims, String returnTo) {}
