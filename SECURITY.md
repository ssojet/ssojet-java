# Security Policy

## Reporting a vulnerability

Please do not open a public issue for a security problem. Report it
privately through GitHub's private vulnerability reporting: the **Security**
tab of this repository, then **Report a vulnerability**.

Include the affected version, a description of the issue and, if possible,
steps to reproduce. We acknowledge reports within three business days and
keep you informed until a fix is released. We credit reporters who wish to
be credited.

## Supported versions

Security fixes are released for the latest minor version. Before 1.0, only
the latest release is supported.

| Version | Supported |
|---------|-----------|
| 0.1.x   | Yes       |

## How this SDK protects you

- **Login** (`SSOJetClient`): authorization code flow with PKCE S256 and a
  fresh 256-bit state and nonce from `SecureRandom` per login; the state is
  compared in constant time before any network call, and each transaction
  is used once and expires after ten minutes. ID tokens are verified with
  Nimbus JOSE+JWT: RS256 only (`none`, `HS*` and every other algorithm are
  refused), exact issuer, audience containing the client ID, `exp`, `iat`
  and `sub` required, `nbf` honoured, at most five minutes of clock leeway
  (60 s by default), and the nonce compared in constant time. An unknown key
  ID causes one JWKS refetch, and refetches are rate-limited (30 s), so
  forged tokens cannot make your server hammer SSOJet. Cached keys expire
  after ten minutes, so a withdrawn key stops being trusted.
- **Redirects**: `returnTo` must be a same-origin path. Absolute URLs,
  `//host`, `/\host`, control characters and their percent-encoded forms
  (decoded up to three times) all fall back to `/`.
- **Spring Boot starter**: server-side sessions; the session is replaced at
  login (no session fixation) and invalidated at logout; the session cookie
  is HttpOnly and `SameSite=Lax`, and Secure on https; logout is POST only
  and requires Spring Security's CSRF token; callback errors are logged, never
  echoed to the browser; login responses are `Cache-Control: no-store`.
- **Cookie sealing** (`CookieSealer`): AES-256-GCM with HKDF-derived keys,
  the purpose bound as additional data, the expiry inside the ciphertext, and
  key rotation.
- **Management API** (`SSOJetManagement`): https only (http only on
  localhost); every ID validated and every free-form path segment
  percent-encoded; redirects are not followed, so the bearer token is never
  sent to another host; the client secret, tokens, invitation links, admin
  portal tokens and webhook secrets never appear in exceptions or
  `toString()`; retries are off by default, and a POST is never retried after
  a server error or network failure.
- **Webhooks** (`WebhookVerifier`): HMAC-SHA256 compared in constant time,
  five-minute replay window in both directions, ambiguous repeated headers
  refused.

## Your part

- Serve your application over https and, behind a TLS-terminating proxy, set
  `server.forward-headers-strategy=native` (or `framework`) so the session
  cookie gets the Secure flag.
- Keep `ssojet.client-secret`, the management secret and the webhook secret
  out of source control.
- Never send management credentials, access tokens, refresh tokens, admin
  portal tokens or invitation links to a browser other than the intended one.
- A management client can act on every tenant: check that the signed-in user
  may perform an action (for example with `isTenantAdmin`) before performing
  it for them.
- Store the `webhook-id` of each processed delivery and skip repeats.
