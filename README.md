# SSOJet Java SDK

The official Java SDK for [SSOJet](https://ssojet.com): OpenID Connect login,
the Management API, webhook verification, and a Spring Boot 3 starter.

| Artifact | What it is |
|---|---|
| `com.ssojet:ssojet-java` | Framework-free core: `SSOJetClient` (login), `SSOJetManagement` (Management API), `WebhookVerifier`, `CookieSealer` |
| `com.ssojet:ssojet-spring-boot-starter` | Spring Boot 3 auto-configuration with Spring Security: login, callback and logout endpoints |

Requires Java 17 or newer. Dependencies: Nimbus JOSE+JWT and Jackson
(core); Spring Boot 3.x and Spring Security 6.x (starter). HTTP uses
`java.net.http.HttpClient`.

> 0.1.0 is not yet published to Maven Central. Until it is, build it
> yourself (see [Development](#development)) and use `mavenLocal()`.

## Install

Gradle (Kotlin DSL):

```kotlin
dependencies {
    implementation("com.ssojet:ssojet-java:0.1.0")
    // or, in a Spring Boot 3 application:
    implementation("com.ssojet:ssojet-spring-boot-starter:0.1.0")
}
```

Maven:

```xml
<dependency>
  <groupId>com.ssojet</groupId>
  <artifactId>ssojet-spring-boot-starter</artifactId>
  <version>0.1.0</version>
</dependency>
```

## Spring Boot quickstart

```properties
ssojet.domain=${SSOJET_DOMAIN}
ssojet.client-id=${SSOJET_CLIENT_ID}
ssojet.client-secret=${SSOJET_CLIENT_SECRET}
# Public URL of this app (with any context path). Register
# https://app.example.com/auth/callback as a redirect URI in SSOJet.
ssojet.app-base-url=https://app.example.com
```

That is all: every request now requires a signed-in user, and the starter
adds three endpoints.

| Endpoint | Method | Purpose |
|---|---|---|
| `/auth/login?returnTo=/path` | GET | Starts a login and redirects to SSOJet |
| `/auth/callback` | GET | Completes the login, then redirects to `returnTo` |
| `/auth/logout` | POST + CSRF token | Ends the session, then redirects to `returnTo` (a same-origin path) or the post-logout page |

The login endpoint forwards `connection_id`, `connection`, `organization`,
`login_hint` and `prompt` to SSOJet's authorization request (for example
`/auth/login?organization=org_123&returnTo=/dashboard`); any other query
parameter is ignored. `returnTo` must be a same-origin path; anything else
becomes `/`.

### Environment variables

Spring's relaxed binding maps the standard SSOJet environment variables onto
the `ssojet.*` properties, so with these set no properties file is needed:

| Environment variable | Property |
|---|---|
| `SSOJET_DOMAIN` | `ssojet.domain` |
| `SSOJET_CLIENT_ID` | `ssojet.client-id` |
| `SSOJET_CLIENT_SECRET` | `ssojet.client-secret` |
| `SSOJET_REDIRECT_URI` | `ssojet.redirect-uri` (full callback URL; replaces `app-base-url` + `callback-path`) |
| `SSOJET_POST_LOGOUT_REDIRECT_URI` | `ssojet.post-logout-redirect-uri` |
| `SSOJET_MANAGEMENT_CLIENT_ID` | `ssojet.management.client-id` |
| `SSOJET_MANAGEMENT_CLIENT_SECRET` | `ssojet.management.client-secret` |
| `SSOJET_WEBHOOK_SECRET` | `ssojet.webhook.secret` |

The starter keeps the session server-side (the servlet session), so it needs
no `SSOJET_SESSION_ENCRYPTION_KEY`; that key is for `CookieSealer` below.

```java
@GetMapping("/me")
String me(@AuthenticationPrincipal SSOJetUser user) {
  return user.getEmail();
}
```

Logout is a form post with Spring Security's CSRF token, for example in
Thymeleaf:

```html
<form th:action="@{/auth/logout}" method="post"><button>Sign out</button></form>
```

To choose which paths are public, define your own chain and apply the
configurer; the default chain then backs off:

```java
@Bean
SecurityFilterChain security(HttpSecurity http) throws Exception {
  http.authorizeHttpRequests(a -> a
          .requestMatchers("/", "/assets/**").permitAll()
          .anyRequest().authenticated())
      .with(SSOJetConfigurer.ssojet(), Customizer.withDefaults());
  return http.build();
}
```

Call your APIs with the user's access token; `SSOJetTokenService` refreshes
it when it is about to expire (request `offline_access`, which is in the
default scopes):

```java
String token = tokenService.getAccessToken(request, response);
```

Authorities default to `ROLE_USER`; define an `SSOJetAuthoritiesMapper` bean
to map claims to your own. Other properties: `ssojet.scope`, `ssojet.issuer`
(only when your tokens' `iss` is not `https://<domain>/`), `ssojet.clock-skew`,
`ssojet.login-path`, `ssojet.callback-path`, `ssojet.logout-path`,
`ssojet.post-logout-path`.

Behind a TLS-terminating proxy, set `server.forward-headers-strategy=native`
so the session cookie is marked Secure.

## Plain Java login

`SSOJetClient` holds no request state: you keep the `LoginTransaction`
between the redirect and the callback, server side or in a cookie sealed with
`CookieSealer`.

```java
SSOJetClient client = SSOJetClient.builder()
    .domain("acme.auth.ssojet.com")
    .clientId(System.getenv("SSOJET_CLIENT_ID"))
    .clientSecret(System.getenv("SSOJET_CLIENT_SECRET"))
    .redirectUri("https://app.example.com/auth/callback")
    .build();

// GET /auth/login
LoginRequest login = client.startLogin(LoginOptions.builder().returnTo("/dashboard").build());
session.setAttribute("ssojet.tx", login.transaction());
response.sendRedirect(login.authorizationUrl().toString());

// GET /auth/callback
LoginTransaction tx = (LoginTransaction) session.getAttribute("ssojet.tx");
session.removeAttribute("ssojet.tx");                 // single use
CallbackResult result = client.handleCallback(CallbackParams.fromParameterMap(request.getParameterMap()), tx);
session.invalidate();                                  // new session after login
HttpSession fresh = request.getSession(true);
fresh.setAttribute("user", result.claims());
fresh.setAttribute("tokens", result.tokens());
response.sendRedirect(result.returnTo());              // already a safe same-origin path
```

Without server-side sessions, seal the transaction into a short-lived
cookie (HttpOnly, Secure, SameSite=Lax):

```java
CookieSealer sealer = CookieSealer.create(List.of(System.getenv("SSOJET_SESSION_ENCRYPTION_KEY"))); // >= 32 random chars
String value = sealer.sealTransaction(login.transaction(), SSOJetClient.TRANSACTION_TTL);
LoginTransaction tx = sealer.unsealTransaction(cookieValue); // throws SessionException if tampered or expired
```

Also available: `client.refresh(refreshToken, expectedSubject)`,
`client.userInfo(accessToken)`, `client.verifyIdToken(idToken, nonce)`,
`client.revokeToken(token, hint)` and `client.logoutUrl(postLogoutUri,
idTokenHint)`. SSOJet's discovery document has no `end_session_endpoint`
today, so `logoutUrl` is empty and logout ends only your local session; it
starts working without an SDK release once SSOJet advertises one.

## Management API

```java
SSOJetManagement management = SSOJetManagement.builder()
    .clientId(System.getenv("SSOJET_MANAGEMENT_CLIENT_ID"))
    .clientSecret(System.getenv("SSOJET_MANAGEMENT_CLIENT_SECRET"))
    .retry(RetryOptions.of(2))          // optional: retries are off by default
    .build();

Tenant tenant = management.createTenant(
    CreateTenantParams.builder("acme", List.of("acme.com")).displayName("Acme").build());

for (User user : management.iterateUsers(ListUsersParams.search("acme.com"))) {
  // pages are fetched lazily
}

if (management.isTenantAdmin(tenantId, signedInUserId)) {
  management.inviteMember(tenantId, InviteMemberParams
      .builder(Person.of("new@acme.com"), Person.of("admin@acme.com"), List.of(roleId))
      .build());
}
```

It covers tenants, users, members and their roles, roles, permissions,
invitations, SCIM directories with their users and groups, IT admin portal
sessions, webhooks and the event log, with the same method names as the
Node SDK (`listTenants`, `getUser`, `assignMemberRoles`, `listEvents`,
`exportEvents`, ...). In the Spring starter, set
`ssojet.management.client-id` and `ssojet.management.client-secret` to get
an `SSOJetManagement` bean.

Failures throw `ManagementApiException` with `status()` (0 when SSOJet could
not be reached), `code()`, `errorCode()` and `errorDescription()`. SSOJet
signals rate limits as HTTP 401 with error code 1030;
`isRateLimited()` covers that and 429. With retries on, rate limits are
retried for every method, while 5xx answers and network failures are retried
only for GET, PUT and DELETE; `Retry-After` is honoured up to 60 seconds.

The token is a client-credentials token, cached and renewed a minute before
it expires, with one request in flight however many threads need it. Keep
this client on the server: it can act on every tenant.

## Webhooks

```java
WebhookVerifier verifier = WebhookVerifier.builder()
    .secret(System.getenv("SSOJET_WEBHOOK_SECRET"))
    .build();

@PostMapping("/webhooks/ssojet")
ResponseEntity<Void> webhook(@RequestBody byte[] body, @RequestHeader HttpHeaders headers) {
  WebhookEvent event;
  try {
    event = verifier.verify(body, headers);     // the raw bytes, not re-serialized JSON
  } catch (WebhookVerificationException e) {
    return ResponseEntity.badRequest().build();
  }
  if (alreadyProcessed(event.id())) {          // SSOJet retries with the same webhook-id
    return ResponseEntity.ok().build();
  }
  // event.event(), event.data() ...
  return ResponseEntity.ok().build();
}
```

Deliveries use Standard Webhooks signatures (`webhook-id`,
`webhook-timestamp`, `webhook-signature`); deliveries more than five minutes
old or in the future are refused. In the Spring starter, set
`ssojet.webhook.secret` to get a `WebhookVerifier` bean.

## Security notes

- PKCE S256, state and nonce on every login; state checked in constant time
  before any network call; transactions are single use and expire after ten
  minutes.
- ID tokens: RS256 only, exact issuer, audience, `exp`/`iat`/`sub` required,
  `nbf`, nonce, at most five minutes of clock leeway; one rate-limited JWKS
  refetch for an unknown key ID.
- `returnTo` is confined to same-origin paths, including encoded variants.
- The starter regenerates the session at login, uses POST + CSRF for logout,
  and never renders callback errors (they may contain attacker input).
- Secrets and tokens never appear in exception messages or `toString()`.

See [SECURITY.md](SECURITY.md) for details and how to report a vulnerability.

## Development

The build is Gradle (Kotlin DSL) with the wrapper, so no local Gradle is
needed, only a JDK 21 (the code compiles to Java 17 bytecode):

```bash
./gradlew build          # Spotless, Checkstyle, Error Prone, tests, JaCoCo (>= 90% lines), Javadoc, jars
./gradlew build -PtestJavaVersion=17   # run the tests on JDK 17 (needs a JDK 17 Gradle can find)
./gradlew publishToMavenLocal
./gradlew spotlessApply  # format
```

Without a local JDK, in Docker:

```bash
docker run --rm -u "$(id -u):$(id -g)" -e HOME=/tmp -v "$PWD":/work -w /work \
  eclipse-temurin:21-jdk ./gradlew build
```

Tests never call SSOJet: they run against WireMock and an in-process OpenID
provider with freshly generated RSA keys.

Why Gradle rather than Maven: the `java-library` plugin separates `api` from
`implementation` dependencies (published as `compile` and `runtime` scopes),
one build file configures both modules, the version catalog
(`gradle/libs.versions.toml`) keeps every version in one place for Dependabot,
and Spring Boot itself is built with Gradle. Consumers see an ordinary Maven
POM either way.

## License

MIT, see [LICENSE](LICENSE).
