# Changelog

All notable changes to this project are documented here. The format follows
[Keep a Changelog](https://keepachangelog.com/en/1.1.0/) and the project uses
[Semantic Versioning](https://semver.org/).

## [Unreleased]

### 0.1.0 (not yet released)

First release of `com.ssojet:ssojet-java` and `com.ssojet:ssojet-spring-boot-starter`.

#### Added

- `SSOJetClient`: OpenID Connect login with discovery (cached, stale copy kept
  on failure), authorization code flow with PKCE S256, CSPRNG state and nonce,
  code exchange (`client_secret_post` when offered, else `client_secret_basic`),
  ID token verification with Nimbus JOSE+JWT (RS256 only, exact issuer,
  audience, `exp`/`iat`/`sub` required, `nbf`, nonce, rate-limited JWKS refetch
  on unknown key IDs), refresh with subject check, userinfo, token revocation,
  and RP-initiated logout when the provider advertises it.
- `ReturnTo`: same-origin redirect sanitizer, including percent-encoded and
  control-character variants.
- `CookieSealer`: AES-256-GCM sealing of cookie values with purpose binding,
  expiry and key rotation, for frameworks without server-side sessions.
- `SSOJetManagement`: the Management API (tenants, users, members, roles,
  permissions, SCIM directories, IT admin portal, webhooks, events,
  invitations) on `java.net.http.HttpClient` and Jackson, with cached
  client-credentials tokens, typed `ManagementApiException`, lazy cursor
  iterators and opt-in retries that honour `Retry-After`.
- `WebhookVerifier`: Standard Webhooks signature verification with a
  five-minute tolerance.
- Spring Boot 3 starter: auto-configured beans, login and callback endpoints,
  POST-only logout with CSRF, session regeneration at login, `SameSite=Lax`
  session cookie, `SSOJetTokenService` for refreshed access tokens. Binds the
  standard `SSOJET_*` environment variables (including `SSOJET_REDIRECT_URI`,
  `SSOJET_POST_LOGOUT_REDIRECT_URI` and `SSOJET_MANAGEMENT_CLIENT_ID`/`_SECRET`);
  `/auth/login` forwards `connection_id`, `connection`, `organization`,
  `login_hint` and `prompt`; `/auth/logout` accepts a same-origin `returnTo`.
