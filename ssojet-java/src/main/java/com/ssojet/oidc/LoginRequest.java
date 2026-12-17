package com.ssojet.oidc;

import java.net.URI;

/**
 * The start of a login: redirect the browser to {@link #authorizationUrl()} and keep {@link
 * #transaction()} for the callback.
 *
 * @param authorizationUrl where to send the browser
 * @param transaction the secrets to keep until the callback
 */
public record LoginRequest(URI authorizationUrl, LoginTransaction transaction) {}
