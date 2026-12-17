package com.ssojet.management;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.ssojet.ConfigurationException;
import com.ssojet.internal.HttpSupport;
import com.ssojet.internal.Json;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.StringJoiner;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.locks.ReentrantLock;
import java.util.regex.Pattern;

/**
 * A client for the SSOJet Management API.
 *
 * <p>It holds a management token (client credentials), so it is for server code only. Never send
 * the token, the client secret, an invitation URL or an admin portal token to a browser.
 *
 * <p>Authorization is yours to enforce: a management token may act on every tenant in the
 * environment. Before acting for a signed-in user, check that the user may manage the tenant (see
 * {@link #isTenantAdmin}).
 *
 * <p>Thread-safe; create one and reuse it. The token is cached and renewed a minute before it
 * expires, with one request in flight however many threads need it.
 *
 * <pre>{@code
 * SSOJetManagement management = SSOJetManagement.builder()
 *     .clientId(System.getenv("SSOJET_MANAGEMENT_CLIENT_ID"))
 *     .clientSecret(System.getenv("SSOJET_MANAGEMENT_CLIENT_SECRET"))
 *     .build();
 * for (User user : management.iterateUsers(ListUsersParams.all())) { ... }
 * }</pre>
 */
public final class SSOJetManagement {
  /** The default API base URL. */
  public static final String DEFAULT_API_URL = "https://api.ssojet.com/api/v1";

  /** Role names SSOJet treats as tenant administrators (case-insensitive). */
  public static final Set<String> TENANT_ADMIN_ROLES =
      Set.of("owner", "admin", "sys_owner", "sys_admin");

  private static final Duration TOKEN_REFRESH_MARGIN = Duration.ofSeconds(60);
  private static final Pattern ID_PATTERN = Pattern.compile("[0-9a-f]{24}");
  private static final Pattern ADMIN_SESSION_DURATION =
      Pattern.compile("[1-9]\\d{0,3}(hour|day|week)");
  private static final Pattern DIGITS = Pattern.compile("\\d+");

  /** SSOJet answers a rate limit with 401 and this error code, not 429. */
  private static final int RATE_LIMIT_ERROR_CODE = 1030;

  /** Error codes that mean the token itself is bad or expired. */
  private static final Set<Integer> TOKEN_ERROR_CODES = Set.of(1003, 1028);

  private static final Set<String> ACTIVE_STATUSES = Set.of("active", "verified");
  private static final Set<String> IDEMPOTENT_METHODS = Set.of("GET", "HEAD", "PUT", "DELETE");

  /** Sleeps between retries; replaced in tests. */
  interface Sleeper {
    void sleep(Duration d) throws InterruptedException;
  }

  private final String clientId;
  private final String clientSecret;
  private final String apiUrl;
  private final String scope;
  private final Duration timeout;
  private final RetryOptions retry;
  private final HttpClient http;
  private final Clock clock;
  private final Sleeper sleeper;

  private final ReentrantLock tokenLock = new ReentrantLock();
  private volatile CachedToken token;

  private record CachedToken(String value, Instant expiresAt) {}

  private SSOJetManagement(Builder b) {
    if (b.clientId == null || b.clientId.isBlank()) {
      throw new ConfigurationException("SSOJetManagement: clientId is required");
    }
    if (b.clientSecret == null || b.clientSecret.isBlank()) {
      throw new ConfigurationException("SSOJetManagement: clientSecret is required");
    }
    String url = b.apiUrl == null ? DEFAULT_API_URL : b.apiUrl.trim();
    while (url.endsWith("/")) {
      url = url.substring(0, url.length() - 1);
    }
    URI parsed;
    try {
      parsed = URI.create(url);
    } catch (IllegalArgumentException e) {
      throw new ConfigurationException("SSOJetManagement: apiUrl is not a URL", e);
    }
    if (!HttpSupport.isHttpsOrLoopback(parsed)
        || parsed.getRawQuery() != null
        || parsed.getRawFragment() != null) {
      throw new ConfigurationException("SSOJetManagement: apiUrl must use https");
    }
    if (b.timeout == null || b.timeout.isZero() || b.timeout.isNegative()) {
      throw new ConfigurationException("SSOJetManagement: timeout must be positive");
    }
    this.clientId = b.clientId.trim();
    this.clientSecret = b.clientSecret;
    this.apiUrl = url;
    this.scope = b.scope;
    this.timeout = b.timeout;
    this.retry = Objects.requireNonNull(b.retry, "retry");
    this.http = b.httpClient != null ? b.httpClient : HttpSupport.newClient(b.timeout);
    this.clock = b.clock;
    this.sleeper = b.sleeper;
  }

  /**
   * A new builder.
   *
   * @return the builder
   */
  public static Builder builder() {
    return new Builder();
  }

  // ---------------------------------------------------------------- tenants

  /**
   * One page of tenants, newest first.
   *
   * @param params paging and search
   * @return the page
   */
  public Page<Tenant> listTenants(ListTenantsParams params) {
    Map<String, Object> q = new LinkedHashMap<>();
    q.put("limit", params.limit());
    q.put("cursor", params.cursor());
    q.put("search", params.search());
    JsonNode data = request("GET", "/tenants", q, null, Mode.DEFAULT);
    return page(data, "tenants", Tenant::from);
  }

  /**
   * Every tenant matching {@code params}, fetching pages as you iterate.
   *
   * @param params search and page size; the cursor is ignored
   * @return the iterable
   */
  public PageIterable<Tenant> iterateTenants(ListTenantsParams params) {
    return new PageIterable<>(c -> listTenants(params.withCursor(c)));
  }

  /**
   * A tenant.
   *
   * @param tenantId the tenant ID
   * @return the tenant
   */
  public Tenant getTenant(String tenantId) {
    return Tenant.from(get("/tenants/" + id(tenantId, "tenantId")));
  }

  /**
   * Creates a tenant.
   *
   * @param params the tenant
   * @return the new tenant
   */
  public Tenant createTenant(CreateTenantParams params) {
    if (params.name() == null || params.name().isBlank()) {
      throw new ConfigurationException("createTenant: name is required");
    }
    if (params.domains() == null || params.domains().isEmpty()) {
      throw new ConfigurationException("createTenant: at least one domain is required");
    }
    ObjectNode body = Json.MAPPER.createObjectNode();
    body.put("name", params.name().trim());
    body.set("domains", strings(params.domains()));
    putIfSet(body, "display_name", params.displayName());
    putIfSet(body, "external_id", params.externalId());
    if (params.metadata() != null) {
      body.set("metadata", Json.MAPPER.valueToTree(params.metadata()));
    }
    if (params.ownerUserIds() != null && !params.ownerUserIds().isEmpty()) {
      body.set("user_ids", strings(idList(params.ownerUserIds(), "ownerUserIds", false)));
    }
    return Tenant.from(request("POST", "/tenants", Map.of(), body, Mode.DEFAULT));
  }

  /**
   * The tenants a user belongs to. Roles are not included: see {@link #getMemberRoles}.
   *
   * @param userId the user ID
   * @return the tenants
   */
  public List<Tenant> listUserTenants(String userId) {
    return Json.objects(
        get("/users/" + id(userId, "userId") + "/tenants"), "tenants", Tenant::from);
  }

  /**
   * Changes a tenant. Only the fields given are sent. SSOJet clears a tenant's metadata when an
   * update omits it, so when {@code metadata} is not given the current value is read first and sent
   * back unchanged.
   *
   * @param tenantId the tenant ID
   * @param params the changes
   * @return the updated tenant
   */
  public Tenant updateTenant(String tenantId, UpdateTenantParams params) {
    String tid = id(tenantId, "tenantId");
    ObjectNode body = Json.MAPPER.createObjectNode();
    putIfSet(body, "name", params.name() == null ? null : params.name().trim());
    putIfSet(body, "display_name", params.displayName());
    putIfSet(body, "external_id", params.externalId());
    if (params.domains() != null) {
      body.set("domains", strings(params.domains()));
    }
    if (params.metadata() != null) {
      body.set("metadata", Json.MAPPER.valueToTree(params.metadata()));
    }
    if (params.allowProfilesOutsideTenant() != null) {
      body.putObject("rules")
          .put("allow_profiles_outside_tenant", params.allowProfilesOutsideTenant());
    }
    if (body.isEmpty()) {
      throw new ConfigurationException("updateTenant: nothing to update");
    }
    if (params.metadata() == null) {
      Map<String, Object> current = getTenant(tid).metadata();
      if (current != null) {
        body.set("metadata", Json.MAPPER.valueToTree(current));
      }
    }
    return Tenant.from(request("PUT", "/tenants/" + tid, Map.of(), body, Mode.DEFAULT));
  }

  /**
   * Deletes a tenant and its memberships, connections and directories.
   *
   * @param tenantId the tenant ID
   */
  public void deleteTenant(String tenantId) {
    delete("/tenants/" + id(tenantId, "tenantId"), null);
  }

  // ------------------------------------------------------------------ users

  /**
   * One page of users, newest first.
   *
   * @param params paging and search
   * @return the page
   */
  public Page<User> listUsers(ListUsersParams params) {
    Map<String, Object> q = new LinkedHashMap<>();
    q.put("limit", params.limit());
    q.put("cursor", params.cursor());
    q.put("search", params.search());
    q.put("search_field", params.searchField());
    return page(request("GET", "/users", q, null, Mode.DEFAULT), "users", User::from);
  }

  /**
   * Every user matching {@code params}, fetching pages as you iterate.
   *
   * @param params search and page size; the cursor is ignored
   * @return the iterable
   */
  public PageIterable<User> iterateUsers(ListUsersParams params) {
    return new PageIterable<>(c -> listUsers(params.withCursor(c)));
  }

  /**
   * A user.
   *
   * @param userId the user ID
   * @return the user
   */
  public User getUser(String userId) {
    return User.from(get("/users/" + id(userId, "userId")));
  }

  /**
   * Creates a user. SSOJet stores the email lower-cased; a duplicate is a 409.
   *
   * @param params the user
   * @return the new user
   */
  public User createUser(CreateUserParams params) {
    if (params.email() == null || params.email().isBlank()) {
      throw new ConfigurationException("createUser: email is required");
    }
    ObjectNode body = Json.MAPPER.createObjectNode();
    body.put("email", params.email().trim());
    putIfSet(body, "phone", params.phone());
    putIfSet(body, "first_name", params.firstName());
    putIfSet(body, "last_name", params.lastName());
    putIfSet(body, "avatar_url", params.avatarUrl());
    if (params.userMetadata() != null) {
      body.set("user_metadata", Json.MAPPER.valueToTree(params.userMetadata()));
    }
    return User.from(request("POST", "/users", Map.of(), body, Mode.DEFAULT));
  }

  /**
   * Changes a user. SSOJet replaces the whole profile on update (a field left out is cleared), so
   * this reads the user first and sends the current values of every field you do not change.
   *
   * @param userId the user ID
   * @param params the changes
   * @return the updated user
   */
  public User updateUser(String userId, UpdateUserParams params) {
    String uid = id(userId, "userId");
    if (params.phone() == null
        && params.firstName() == null
        && params.lastName() == null
        && params.avatarUrl() == null
        && params.userMetadata() == null
        && params.isActive() == null) {
      throw new ConfigurationException("updateUser: nothing to update");
    }
    User current = getUser(uid);
    ObjectNode body = Json.MAPPER.createObjectNode();
    putIfSet(body, "phone", pick(params.phone(), current.phone()));
    putIfSet(body, "first_name", pick(params.firstName(), current.firstName()));
    putIfSet(body, "last_name", pick(params.lastName(), current.lastName()));
    putIfSet(body, "avatar_url", pick(params.avatarUrl(), current.avatarUrl()));
    Map<String, Object> metadata = pick(params.userMetadata(), current.userMetadata());
    if (metadata != null) {
      body.set("user_metadata", Json.MAPPER.valueToTree(metadata));
    }
    if (params.isActive() != null) {
      body.put("is_active", params.isActive());
    }
    return User.from(request("PUT", "/users/" + uid, Map.of(), body, Mode.DEFAULT));
  }

  /**
   * Deletes a user.
   *
   * @param userId the user ID
   */
  public void deleteUser(String userId) {
    delete("/users/" + id(userId, "userId"), null);
  }

  /**
   * The user's roles from {@code GET /users/{id}/roles}. SSOJet currently answers that endpoint
   * with the user's tenants instead of roles; when it does, this throws {@code unexpected_response}
   * rather than return a wrong empty list. Use {@link #listMemberRoles} for a user's roles in a
   * tenant.
   *
   * @param userId the user ID
   * @return the roles
   */
  public List<Role> listUserRoles(String userId) {
    String path = "/users/" + id(userId, "userId") + "/roles";
    JsonNode data = get(path);
    requireArray(data, "roles", "GET", path);
    return Json.objects(data, "roles", Role::from);
  }

  /**
   * The user's permissions from {@code GET /users/{id}/permissions}. Like {@link #listUserRoles},
   * it throws {@code unexpected_response} while SSOJet answers with the user's tenants.
   *
   * @param userId the user ID
   * @return the permissions
   */
  public List<Permission> listUserPermissions(String userId) {
    String path = "/users/" + id(userId, "userId") + "/permissions";
    JsonNode data = get(path);
    requireArray(data, "permissions", "GET", path);
    return Json.objects(data, "permissions", Permission::from);
  }

  /**
   * Low-level {@code PUT /users/{id}/roles}. SSOJet expects the ID of the user's membership row and
   * role keys, not a tenant ID and role IDs, and skips unknown keys without an error. Prefer {@link
   * #assignMemberRoles}.
   *
   * @param userId the user ID
   * @param membershipId the membership row ID
   * @param roleKeys role keys
   * @return the user
   */
  public User assignUserRoles(String userId, String membershipId, List<String> roleKeys) {
    if (roleKeys == null || roleKeys.isEmpty()) {
      throw new ConfigurationException("assignUserRoles: roleKeys must not be empty");
    }
    ObjectNode body = Json.MAPPER.createObjectNode();
    body.put("tenant_id", id(membershipId, "membershipId"));
    body.set("role_ids", strings(roleKeys));
    return User.from(
        request("PUT", "/users/" + id(userId, "userId") + "/roles", Map.of(), body, Mode.DEFAULT));
  }

  /**
   * The user's MFA factors and passkeys. Secrets are never returned.
   *
   * @param userId the user ID
   * @return the methods
   */
  public List<AuthenticationMethod> listUserAuthenticationMethods(String userId) {
    return Json.objects(
        get("/users/" + id(userId, "userId") + "/authentication-methods"),
        "authenticators",
        AuthenticationMethod::from);
  }

  /**
   * The user's most recent sign-ins (up to 100; the API does not page this list).
   *
   * @param userId the user ID
   * @return the entries
   */
  public List<AuditLogEntry> listUserAuditLogs(String userId) {
    JsonNode data =
        request(
            "GET",
            "/users/" + id(userId, "userId") + "/audit/logs",
            Map.of("event", "login"),
            null,
            Mode.DEFAULT);
    return Json.objects(data, "audit_logs", AuditLogEntry::from);
  }

  // ---------------------------------------------------------------- members

  /**
   * Members of a tenant, with their roles: one page of up to {@code limit} (1-50, default 50). The
   * API does not page this list yet, so only the first 50 members of a larger tenant are returned.
   *
   * @param tenantId the tenant ID
   * @param limit page size, or null for 50
   * @return the members
   */
  public List<Member> listMembers(String tenantId, Integer limit) {
    String tid = id(tenantId, "tenantId");
    JsonNode data =
        request(
            "GET",
            "/tenants/" + tid + "/users/list",
            Map.of("limit", limit == null ? 50 : limit),
            null,
            Mode.DEFAULT);
    Set<String> seen = new LinkedHashSet<>();
    List<Member> out = new ArrayList<>();
    for (Member m : Json.objects(data, "users", u -> Member.from(u, tid))) {
      if (seen.add(m.id())) {
        out.add(m);
      }
    }
    return List.copyOf(out);
  }

  /**
   * A user's roles in a tenant, or empty when the user is not an active member. Use it to decide
   * whether a signed-in user may manage the tenant.
   *
   * @param tenantId the tenant ID
   * @param userId the user ID
   * @return the roles, or empty for a non-member or an invited (pending) user
   */
  public Optional<List<MemberRole>> getMemberRoles(String tenantId, String userId) {
    String uid = id(userId, "userId");
    return listMembers(tenantId, null).stream()
        .filter(m -> m.id().equals(uid) && ACTIVE_STATUSES.contains(m.status()))
        .findFirst()
        .map(Member::roles);
  }

  /**
   * True when the user is an active member of the tenant with an owner or admin role, by the same
   * rule SSOJet applies. Invited (pending) users are not admins. Do not use the {@code tenants}
   * claim of a token for this: it is a snapshot from sign-in and includes pending invitations.
   *
   * @param tenantId the tenant ID
   * @param userId the user ID
   * @return whether the user administers the tenant
   */
  public boolean isTenantAdmin(String tenantId, String userId) {
    return getMemberRoles(tenantId, userId)
        .map(
            roles ->
                roles.stream()
                    .anyMatch(
                        r -> TENANT_ADMIN_ROLES.contains(r.name().trim().toLowerCase(Locale.ROOT))))
        .orElse(false);
  }

  /**
   * A member's roles in a tenant, with their permission IDs.
   *
   * @param tenantId the tenant ID
   * @param userId the user ID
   * @return the roles
   */
  public List<Role> listMemberRoles(String tenantId, String userId) {
    return Json.objects(
        get("/tenants/" + id(tenantId, "tenantId") + "/users/" + id(userId, "userId") + "/roles"),
        "roles",
        Role::from);
  }

  /**
   * Sets a member's roles in a tenant: the list replaces the current roles. SSOJet refuses to take
   * the owner role from a tenant's last owner ({@code last_owner}).
   *
   * @param tenantId the tenant ID
   * @param userId the user ID
   * @param roleIds the role IDs
   */
  public void assignMemberRoles(String tenantId, String userId, List<String> roleIds) {
    ObjectNode body = Json.MAPPER.createObjectNode();
    body.set("role_ids", strings(idList(roleIds, "roleIds", true)));
    request(
        "POST",
        "/tenants/" + id(tenantId, "tenantId") + "/users/" + id(userId, "userId") + "/roles",
        Map.of(),
        body,
        Mode.DEFAULT);
  }

  /**
   * Adds existing users as active members, with no roles.
   *
   * @param tenantId the tenant ID
   * @param userIds the user IDs
   */
  public void addMembers(String tenantId, List<String> userIds) {
    ObjectNode body = Json.MAPPER.createObjectNode();
    body.set("user_ids", strings(idList(userIds, "userIds", true)));
    request(
        "POST", "/tenants/" + id(tenantId, "tenantId") + "/users", Map.of(), body, Mode.DEFAULT);
  }

  /**
   * Removes members (and any pending invitation of theirs). SSOJet refuses to remove a tenant's
   * last owner: that throws with code {@code last_owner}.
   *
   * @param tenantId the tenant ID
   * @param userIds the user IDs
   */
  public void removeMembers(String tenantId, List<String> userIds) {
    ObjectNode body = Json.MAPPER.createObjectNode();
    body.set("user_ids", strings(idList(userIds, "userIds", true)));
    delete("/tenants/" + id(tenantId, "tenantId") + "/users", body);
  }

  // ------------------------------------------------------------------ roles

  /**
   * Roles defined in the environment.
   *
   * @param params paging; limit 1-50, default 50
   * @return the roles
   */
  public List<Role> listRoles(ListParams params) {
    Map<String, Object> q = new LinkedHashMap<>();
    q.put("limit", params.limit() == null ? 50 : params.limit());
    q.put("cursor", params.cursor());
    JsonNode data = request("GET", "/roles", q, null, Mode.DEFAULT);
    // The list endpoint does not return permission IDs.
    return Json.objects(
        data,
        "roles",
        r ->
            new Role(
                Json.strOrEmpty(r, "id"),
                Json.strOrEmpty(r, "name"),
                Json.str(r, "description"),
                Json.notFalse(r, "is_active"),
                null));
  }

  /**
   * A role with its permission IDs.
   *
   * @param roleId the role ID
   * @return the role
   */
  public Role getRole(String roleId) {
    return Role.from(get("/roles/" + id(roleId, "roleId")));
  }

  /**
   * Creates a role.
   *
   * @param params the role
   * @return the new role
   */
  public Role createRole(CreateRoleParams params) {
    if (params.name() == null || params.name().isBlank()) {
      throw new ConfigurationException("createRole: name is required");
    }
    ObjectNode body = Json.MAPPER.createObjectNode();
    body.put("name", params.name().trim());
    putIfSet(body, "description", params.description());
    if (params.permissionIds() != null) {
      body.set("permission_ids", strings(idList(params.permissionIds(), "permissionIds", false)));
    }
    return Role.from(request("POST", "/roles", Map.of(), body, Mode.DEFAULT));
  }

  /**
   * Changes a role. A null field keeps its value. Default roles cannot be changed.
   *
   * @param roleId the role ID
   * @param params the changes
   * @return the updated role
   */
  public Role updateRole(String roleId, UpdateRoleParams params) {
    String rid = id(roleId, "roleId");
    ObjectNode body = Json.MAPPER.createObjectNode();
    putIfSet(body, "name", params.name() == null ? null : params.name().trim());
    putIfSet(body, "description", params.description());
    if (params.permissionIds() != null) {
      body.set("permission_ids", strings(idList(params.permissionIds(), "permissionIds", false)));
    }
    if (body.isEmpty()) {
      throw new ConfigurationException("updateRole: nothing to update");
    }
    return Role.from(request("PUT", "/roles/" + rid, Map.of(), body, Mode.DEFAULT));
  }

  /**
   * Deletes a role. Default roles cannot be deleted.
   *
   * @param roleId the role ID
   */
  public void deleteRole(String roleId) {
    delete("/roles/" + id(roleId, "roleId"), null);
  }

  /**
   * Sets a role's permissions: the list replaces the current one (an empty list removes them all).
   * SSOJet silently drops IDs of unknown permissions, so check {@link Role#permissionIds()} on the
   * result.
   *
   * @param roleId the role ID
   * @param permissionIds the permission IDs
   * @return the role
   */
  public Role assignRolePermissions(String roleId, List<String> permissionIds) {
    if (permissionIds == null) {
      throw new ConfigurationException("assignRolePermissions: permissionIds must be a list");
    }
    ObjectNode body = Json.MAPPER.createObjectNode();
    body.put("id", id(roleId, "roleId"));
    body.set("permission_ids", strings(idList(permissionIds, "permissionIds", false)));
    return Role.from(request("PUT", "/roles/assignpermission", Map.of(), body, Mode.DEFAULT));
  }

  // ------------------------------------------------------------ permissions

  /**
   * One page of permissions, newest first.
   *
   * @param params paging; limit 1-50, default 50
   * @return the page
   */
  public Page<Permission> listPermissions(ListParams params) {
    return page(
        request("GET", "/permissions", paging(params), null, Mode.DEFAULT),
        "permissions",
        Permission::from);
  }

  /**
   * Every permission, fetching pages as you iterate.
   *
   * @param params page size; the cursor is ignored
   * @return the iterable
   */
  public PageIterable<Permission> iteratePermissions(ListParams params) {
    return new PageIterable<>(c -> listPermissions(params.withCursor(c)));
  }

  /**
   * A permission.
   *
   * @param permissionId the permission ID
   * @return the permission
   */
  public Permission getPermission(String permissionId) {
    return Permission.from(get("/permissions/" + id(permissionId, "permissionId")));
  }

  /**
   * Creates a permission.
   *
   * @param name the name
   * @param description the description, or null
   * @return the new permission
   */
  public Permission createPermission(String name, String description) {
    if (name == null || name.isBlank()) {
      throw new ConfigurationException("createPermission: name is required");
    }
    ObjectNode body = Json.MAPPER.createObjectNode();
    body.put("name", name.trim());
    putIfSet(body, "description", description);
    return Permission.from(request("POST", "/permissions", Map.of(), body, Mode.DEFAULT));
  }

  /**
   * Changes a permission. A null field keeps its value.
   *
   * @param permissionId the permission ID
   * @param params the changes
   * @return the updated permission
   */
  public Permission updatePermission(String permissionId, UpdatePermissionParams params) {
    String pid = id(permissionId, "permissionId");
    ObjectNode body = Json.MAPPER.createObjectNode();
    putIfSet(body, "name", params.name() == null ? null : params.name().trim());
    putIfSet(body, "description", params.description());
    if (params.isActive() != null) {
      body.put("is_active", params.isActive());
    }
    if (body.isEmpty()) {
      throw new ConfigurationException("updatePermission: nothing to update");
    }
    return Permission.from(request("PUT", "/permissions/" + pid, Map.of(), body, Mode.DEFAULT));
  }

  /**
   * Deletes a permission.
   *
   * @param permissionId the permission ID
   */
  public void deletePermission(String permissionId) {
    delete("/permissions/" + id(permissionId, "permissionId"), null);
  }

  // ------------------------------------------------------------ directories

  /**
   * One page of the tenant's SCIM directories.
   *
   * @param tenantId the tenant ID
   * @param params paging; limit 1-50, default 10
   * @return the page
   */
  public Page<Directory> listDirectories(String tenantId, ListParams params) {
    return page(
        request(
            "GET",
            "/tenants/" + id(tenantId, "tenantId") + "/directories",
            paging(params),
            null,
            Mode.DEFAULT),
        "directories",
        Directory::from);
  }

  /**
   * Every SCIM directory of a tenant, fetching pages as you iterate.
   *
   * @param tenantId the tenant ID
   * @param params page size; the cursor is ignored
   * @return the iterable
   */
  public PageIterable<Directory> iterateDirectories(String tenantId, ListParams params) {
    id(tenantId, "tenantId");
    return new PageIterable<>(c -> listDirectories(tenantId, params.withCursor(c)));
  }

  /**
   * A SCIM directory.
   *
   * @param tenantId the tenant ID
   * @param directoryId the directory ID
   * @return the directory
   */
  public Directory getDirectory(String tenantId, String directoryId) {
    return Directory.from(get(directoryPath(tenantId, directoryId)));
  }

  /**
   * One page of users provisioned into a directory.
   *
   * @param tenantId the tenant ID
   * @param directoryId the directory ID
   * @param params paging; limit 1-50, default 10
   * @return the page
   */
  public Page<DirectoryUser> listDirectoryUsers(
      String tenantId, String directoryId, ListParams params) {
    return page(
        request(
            "GET",
            directoryPath(tenantId, directoryId) + "/users",
            paging(params),
            null,
            Mode.DEFAULT),
        "users",
        DirectoryUser::from);
  }

  /**
   * Every user of a directory, fetching pages as you iterate.
   *
   * @param tenantId the tenant ID
   * @param directoryId the directory ID
   * @param params page size; the cursor is ignored
   * @return the iterable
   */
  public PageIterable<DirectoryUser> iterateDirectoryUsers(
      String tenantId, String directoryId, ListParams params) {
    directoryPath(tenantId, directoryId);
    return new PageIterable<>(c -> listDirectoryUsers(tenantId, directoryId, params.withCursor(c)));
  }

  /**
   * A user of a directory.
   *
   * @param tenantId the tenant ID
   * @param directoryId the directory ID
   * @param userId the SCIM user ID (any string; it is percent-encoded)
   * @return the user
   */
  public DirectoryUser getDirectoryUser(String tenantId, String directoryId, String userId) {
    return DirectoryUser.from(
        get(directoryPath(tenantId, directoryId) + "/users/" + segment(userId, "userId")));
  }

  /**
   * Groups of a directory: the first {@code limit} (1-50, default 10). The API ignores its cursor
   * for groups, so this returns one page only.
   *
   * @param tenantId the tenant ID
   * @param directoryId the directory ID
   * @param limit page size, or null
   * @return the groups
   */
  public List<DirectoryGroup> listDirectoryGroups(
      String tenantId, String directoryId, Integer limit) {
    Map<String, Object> q = new LinkedHashMap<>();
    q.put("limit", limit);
    return Json.objects(
        request("GET", directoryPath(tenantId, directoryId) + "/groups", q, null, Mode.DEFAULT),
        "groups",
        DirectoryGroup::from);
  }

  /**
   * A group of a directory.
   *
   * @param tenantId the tenant ID
   * @param directoryId the directory ID
   * @param groupId the group ID (any string; it is percent-encoded)
   * @return the group
   */
  public DirectoryGroup getDirectoryGroup(String tenantId, String directoryId, String groupId) {
    return DirectoryGroup.from(
        get(directoryPath(tenantId, directoryId) + "/groups/" + segment(groupId, "groupId")));
  }

  private String directoryPath(String tenantId, String directoryId) {
    return "/tenants/"
        + id(tenantId, "tenantId")
        + "/directories/"
        + id(directoryId, "directoryId");
  }

  // ------------------------------------------------------- IT admin portal

  /**
   * Starts an IT admin portal session for a tenant, replacing any earlier one. The returned token
   * is a secret for the tenant's IT admin only.
   *
   * @param tenantId the tenant ID
   * @param duration a whole number of hours, days or weeks, e.g. {@code 2hour}, {@code 1day}; null
   *     for {@code 1hour}
   * @return the session
   */
  public AdminSession createAdminSession(String tenantId, String duration) {
    String d = duration == null ? "1hour" : duration;
    // SSOJet turns any other unit ("1h", "7d") into 10 minutes without an error.
    if (!ADMIN_SESSION_DURATION.matcher(d).matches()) {
      throw new ConfigurationException(
          "createAdminSession: duration must look like 2hour, 1day or 1week");
    }
    ObjectNode body = Json.MAPPER.createObjectNode().put("duration", d);
    return AdminSession.from(
        request(
            "POST",
            "/tenants/" + id(tenantId, "tenantId") + "/admin-session",
            Map.of(),
            body,
            Mode.DEFAULT));
  }

  /**
   * The tenant's current admin portal session. {@link AdminSession#sessionToken()} is empty once
   * revoked.
   *
   * @param tenantId the tenant ID
   * @return the session
   */
  public AdminSession getAdminSession(String tenantId) {
    return AdminSession.from(get("/tenants/" + id(tenantId, "tenantId") + "/admin-session"));
  }

  /**
   * Revokes the tenant's admin portal session.
   *
   * @param tenantId the tenant ID
   */
  public void deleteAdminSession(String tenantId) {
    delete("/tenants/" + id(tenantId, "tenantId") + "/admin-session", null);
  }

  /**
   * A fresh one-hour admin portal session, replacing any earlier one (the {@code
   * portal/generate_link} endpoint). It returns the portal URL and token, not a ready-made link.
   *
   * @param tenantId the tenant ID
   * @return the session
   */
  public AdminSession generatePortalLink(String tenantId) {
    // A GET that creates a session: never retried, so one call makes one session.
    return AdminSession.from(
        request(
            "GET",
            "/tenants/" + id(tenantId, "tenantId") + "/portal/generate_link",
            Map.of(),
            null,
            Mode.NO_RETRY));
  }

  // --------------------------------------------------------------- webhooks

  /**
   * Active webhook endpoints, with their signing secrets.
   *
   * @return the webhooks
   */
  public List<Webhook> listWebhooks() {
    return Json.objects(get("/project/webhooks"), "webhooks", Webhook::from);
  }

  /**
   * Adds an endpoint. SSOJet generates its signing secret, returned here.
   *
   * @param url the https URL
   * @param events the events to deliver
   * @return the webhook
   */
  public Webhook createWebhook(String url, List<String> events) {
    ObjectNode body = Json.MAPPER.createObjectNode();
    body.put("url", webhookUrl(url));
    body.set("events", strings(eventNames(events)));
    return Webhook.from(request("POST", "/project/webhooks", Map.of(), body, Mode.DEFAULT));
  }

  /**
   * Changes an endpoint. SSOJet replaces every field on update, so the current values are read
   * first and kept for anything you leave null.
   *
   * @param webhookId the webhook ID
   * @param params the changes
   * @return the updated webhook
   */
  public Webhook updateWebhook(String webhookId, UpdateWebhookParams params) {
    String wid = id(webhookId, "webhookId");
    if (params.url() == null && params.events() == null && params.status() == null) {
      throw new ConfigurationException("updateWebhook: nothing to update");
    }
    Webhook current =
        listWebhooks().stream()
            .filter(w -> w.id().equals(wid))
            .findFirst()
            .orElseThrow(
                () ->
                    new ManagementApiException(
                        400, "webhook_not_found", "Webhook not found", null, null, null));
    ObjectNode body = Json.MAPPER.createObjectNode();
    body.put("url", params.url() == null ? current.url() : webhookUrl(params.url()));
    body.set(
        "events",
        strings(params.events() == null ? current.events() : eventNames(params.events())));
    body.put("status", params.status() == null ? current.status() : params.status());
    return Webhook.from(request("PUT", "/project/webhooks/" + wid, Map.of(), body, Mode.DEFAULT));
  }

  /**
   * Deletes an endpoint.
   *
   * @param webhookId the webhook ID
   */
  public void deleteWebhook(String webhookId) {
    delete("/project/webhooks/" + id(webhookId, "webhookId"), null);
  }

  /**
   * Sends a test delivery (data {@code {"test": true}}) and reports how the endpoint answered.
   *
   * @param webhookId the webhook ID
   * @param event the event to send, or null for the webhook's first one
   * @return the result
   */
  public WebhookTestResult testWebhook(String webhookId, String event) {
    ObjectNode body = null;
    if (event != null && !event.isEmpty()) {
      body = Json.MAPPER.createObjectNode().put("event", event);
    }
    return WebhookTestResult.from(
        request(
            "POST",
            "/project/webhooks/" + id(webhookId, "webhookId") + "/test",
            Map.of(),
            body,
            Mode.DEFAULT));
  }

  // ----------------------------------------------------------------- events

  /**
   * One page of the event log, newest first.
   *
   * @param params filters and paging
   * @return the page
   */
  public Page<AuditEvent> listEvents(ListEventsParams params) {
    Map<String, Object> q = eventFilters(params);
    q.put("limit", params.limit());
    q.put("cursor", params.cursor());
    return page(request("GET", "/events", q, null, Mode.DEFAULT), "events", AuditEvent::from);
  }

  /**
   * Every event matching {@code params}, fetching pages as you iterate.
   *
   * @param params filters and page size; the cursor is ignored
   * @return the iterable
   */
  public PageIterable<AuditEvent> iterateEvents(ListEventsParams params) {
    return new PageIterable<>(c -> listEvents(params.withCursor(c)));
  }

  /**
   * An event.
   *
   * @param eventId the event ID (any string; it is percent-encoded)
   * @return the event
   */
  public AuditEvent getEvent(String eventId) {
    return AuditEvent.from(get("/events/" + segment(eventId, "eventId")));
  }

  /**
   * Events matching the filters as CSV (columns {@code id,name,summary,status,session_id,
   * created_at,ip_address,user_agent,data}), at most 10,000 rows. Cells starting with {@code = +
   * - @} are prefixed with {@code '} against formula injection. Limit and cursor are ignored.
   *
   * @param params filters
   * @return the CSV text
   */
  public String exportEvents(ListEventsParams params) {
    JsonNode data = request("GET", "/events/export", eventFilters(params), null, Mode.TEXT);
    return Json.strOrEmpty(data, TEXT_FIELD);
  }

  // ------------------------------------------------------------ invitations

  /**
   * Invites someone to a tenant. By default SSOJet sends the invitation email.
   *
   * @param tenantId the tenant ID
   * @param params the invitation
   * @return the invitation, with its secret URL
   */
  public CreatedInvitation inviteMember(String tenantId, InviteMemberParams params) {
    if (params.invitee() == null || params.invitee().email().isBlank()) {
      throw new ConfigurationException("inviteMember: invitee.email is required");
    }
    if (params.inviter() == null || params.inviter().email().isBlank()) {
      throw new ConfigurationException("inviteMember: inviter.email is required");
    }
    ObjectNode body = Json.MAPPER.createObjectNode();
    body.set("invitee", person(params.invitee()));
    body.set("inviter", person(params.inviter()));
    body.set("role_ids", strings(idList(params.roleIds(), "roleIds", true)));
    if (params.expiresInMinutes() != null) {
      body.put("expire_in_minutes", params.expiresInMinutes());
    }
    // SSOJet defaults this to false; this SDK defaults it to true.
    body.put("send_invitation_email", params.sendEmail());
    return CreatedInvitation.from(
        request(
            "POST",
            "/tenants/" + id(tenantId, "tenantId") + "/invitations",
            Map.of(),
            body,
            Mode.DEFAULT));
  }

  /**
   * One page of pending invitations, newest first. Accepted and revoked ones are not listed.
   *
   * @param tenantId the tenant ID
   * @param params paging; limit default 50
   * @return the page
   */
  public Page<Invitation> listInvitations(String tenantId, ListParams params) {
    Map<String, Object> q = new LinkedHashMap<>();
    q.put("status", "pending");
    q.put("limit", params.limit() == null ? 50 : params.limit());
    q.put("cursor", params.cursor());
    JsonNode data =
        request(
            "GET", "/tenants/" + id(tenantId, "tenantId") + "/invitations", q, null, Mode.DEFAULT);
    String field = data.has("invitation") ? "invitation" : "invitations";
    return new Page<>(Json.objects(data, field, Invitation::from), Json.str(data, "next_cursor"));
  }

  /**
   * Every pending invitation of a tenant, fetching pages as you iterate.
   *
   * @param tenantId the tenant ID
   * @param params page size; the cursor is ignored
   * @return the iterable
   */
  public PageIterable<Invitation> iterateInvitations(String tenantId, ListParams params) {
    id(tenantId, "tenantId");
    return new PageIterable<>(c -> listInvitations(tenantId, params.withCursor(c)));
  }

  /**
   * Sends the invitation email again with a new link; the old link stops working. The expiry is not
   * extended: to renew an expired invitation, revoke it and invite again.
   *
   * @param tenantId the tenant ID
   * @param invitationId the invitation ID
   * @return the invitation, with its new secret URL
   */
  public CreatedInvitation resendInvitation(String tenantId, String invitationId) {
    ObjectNode body =
        Json.MAPPER.createObjectNode().put("invitation_id", id(invitationId, "invitationId"));
    return CreatedInvitation.from(
        request(
            "POST",
            "/tenants/" + id(tenantId, "tenantId") + "/invitations/resend",
            Map.of(),
            body,
            Mode.DEFAULT));
  }

  /**
   * Accepts an invitation on the invitee's behalf, with the {@code invitation_id} and {@code
   * invitation_token} from the invitation link. This endpoint is public: no management token and no
   * client ID are sent.
   *
   * @param tenantId the tenant ID
   * @param invitationId the invitation ID
   * @param invitationToken the invitation token
   * @return the result
   */
  public AcceptedInvitation acceptInvitation(
      String tenantId, String invitationId, String invitationToken) {
    if (invitationToken == null || invitationToken.isEmpty()) {
      throw new ConfigurationException("acceptInvitation: invitationToken is required");
    }
    ObjectNode body = Json.MAPPER.createObjectNode();
    body.put("invitation_id", id(invitationId, "invitationId"));
    body.put("invitation_token", invitationToken);
    return AcceptedInvitation.from(
        request(
            "POST",
            "/tenants/" + id(tenantId, "tenantId") + "/invitations/accept",
            Map.of(),
            body,
            Mode.ANONYMOUS));
  }

  /**
   * Revokes a pending invitation.
   *
   * @param tenantId the tenant ID
   * @param invitationId the invitation ID
   */
  public void revokeInvitation(String tenantId, String invitationId) {
    request(
        "DELETE",
        "/tenants/" + id(tenantId, "tenantId") + "/invitations",
        Map.of("invitation_id", id(invitationId, "invitationId")),
        null,
        Mode.DEFAULT);
  }

  // --------------------------------------------------------------- plumbing

  private enum Mode {
    DEFAULT,
    /** Do not retry 5xx or network failures (the request is not idempotent). */
    NO_RETRY,
    /** Send no bearer token and no client_id (public endpoints). */
    ANONYMOUS,
    /** Return the body as text in {@link #TEXT_FIELD}. */
    TEXT
  }

  private static final String TEXT_FIELD = "__text";

  private JsonNode get(String path) {
    return request("GET", path, Map.of(), null, Mode.DEFAULT);
  }

  private void delete(String path, JsonNode body) {
    request("DELETE", path, Map.of(), body, Mode.DEFAULT);
  }

  private String accessToken() {
    CachedToken t = token;
    if (fresh(t)) {
      return t.value();
    }
    tokenLock.lock();
    try {
      // Another thread may have fetched one while this one waited: one request in flight.
      CachedToken again = token;
      return fresh(again) ? again.value() : fetchToken();
    } finally {
      tokenLock.unlock();
    }
  }

  private boolean fresh(CachedToken t) {
    return t != null && t.expiresAt().minus(TOKEN_REFRESH_MARGIN).isAfter(clock.instant());
  }

  private String fetchToken() {
    ObjectNode body = Json.MAPPER.createObjectNode();
    body.put("grant_type", "client_credentials");
    body.put("client_id", clientId);
    body.put("client_secret", clientSecret);
    if (scope != null) {
      body.put("scope", scope);
    }
    HttpRequest req =
        HttpRequest.newBuilder(URI.create(apiUrl + "/oauth2/token"))
            .timeout(timeout)
            // SSOJet matches this header exactly: no charset parameter.
            .header("Content-Type", "application/json")
            .header("Accept", "application/json")
            .header("User-Agent", HttpSupport.USER_AGENT)
            .POST(HttpRequest.BodyPublishers.ofString(body.toString()))
            .build();
    HttpSupport.Response res = send(req);
    JsonNode data = Json.parseLenient(res.body());
    String value = Json.str(data, "access_token");
    if (!res.ok() || value == null) {
      throw apiError(res.status(), data, res.body(), "Could not get a management token");
    }
    long expiresIn = Json.num(data, "expires_in");
    token = new CachedToken(value, clock.instant().plusSeconds(expiresIn > 0 ? expiresIn : 3600));
    return value;
  }

  private JsonNode request(
      String method, String path, Map<String, ?> query, JsonNode body, Mode mode) {
    StringJoiner q = new StringJoiner("&");
    boolean anonymous = mode == Mode.ANONYMOUS;
    if (!anonymous) {
      // Selects the project environment; must match the token's client.
      q.add("client_id=" + HttpSupport.encode(clientId));
    }
    query.forEach(
        (k, v) -> {
          if (v instanceof List<?> list) {
            for (Object x : list) {
              q.add(HttpSupport.encode(k) + "=" + HttpSupport.encode(String.valueOf(x)));
            }
          } else if (v != null && !"".equals(v)) {
            q.add(HttpSupport.encode(k) + "=" + HttpSupport.encode(String.valueOf(v)));
          }
        });
    URI uri = URI.create(apiUrl + path + (q.length() > 0 ? "?" + q : ""));
    String payload = body == null ? null : body.toString();
    boolean idempotent = IDEMPOTENT_METHODS.contains(method) && mode != Mode.NO_RETRY;

    int retries = 0;
    boolean renewedToken = false;
    while (true) {
      HttpRequest.Builder req =
          HttpRequest.newBuilder(uri)
              .timeout(timeout)
              .header("Accept", "application/json")
              .header("User-Agent", HttpSupport.USER_AGENT);
      if (!anonymous) {
        req.header("Authorization", "Bearer " + accessToken());
      }
      if (payload != null) {
        req.header("Content-Type", "application/json");
        req.method(method, HttpRequest.BodyPublishers.ofString(payload));
      } else {
        req.method(method, HttpRequest.BodyPublishers.noBody());
      }
      HttpSupport.Response res;
      try {
        res = send(req.build());
      } catch (ManagementApiException e) {
        if (idempotent && retries < retry.maxRetries()) {
          pause(backoff(retries++));
          continue;
        }
        throw e;
      }
      if (res.ok()) {
        if (mode == Mode.TEXT) {
          return Json.MAPPER.createObjectNode().put(TEXT_FIELD, res.body());
        }
        JsonNode data = Json.parseLenient(res.body());
        return data.isObject() ? data : Json.MAPPER.createObjectNode();
      }
      JsonNode data = Json.parseLenient(res.body());
      int errorCode = (int) Json.num(data, "error_code");
      // A token revoked or expired early: get a new one and retry once.
      if (!anonymous
          && res.status() == 401
          && !renewedToken
          && TOKEN_ERROR_CODES.contains(errorCode)) {
        renewedToken = true;
        token = null;
        continue;
      }
      boolean rateLimited = res.status() == 429 || errorCode == RATE_LIMIT_ERROR_CODE;
      boolean retryable = rateLimited || (idempotent && res.status() >= 500 && res.status() != 501);
      if (retryable && retries < retry.maxRetries()) {
        Duration wait = retryAfter(res.headers().firstValue("Retry-After").orElse(null));
        if (wait == null || wait.compareTo(retry.maxRetryAfter()) <= 0) {
          pause(wait != null ? wait : backoff(retries));
          retries++;
          continue;
        }
      }
      throw apiError(res.status(), data, res.body(), method + " " + path + " failed");
    }
  }

  private HttpSupport.Response send(HttpRequest request) {
    try {
      return HttpSupport.send(http, request);
    } catch (IOException e) {
      throw new ManagementApiException(
          0,
          "network_error",
          "Could not reach the SSOJet Management API (" + request.uri().getHost() + ")",
          null,
          null,
          e);
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
      throw new ManagementApiException(
          0, "network_error", "Interrupted while calling the SSOJet Management API", null, null, e);
    }
  }

  private void pause(Duration d) {
    try {
      sleeper.sleep(d);
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
      throw new ManagementApiException(
          0, "network_error", "Interrupted while waiting to retry", null, null, e);
    }
  }

  /** Exponential backoff with equal jitter: half fixed, half random. */
  Duration backoff(int attempt) {
    long base = retry.baseDelay().toMillis();
    long cap = Math.min(retry.maxDelay().toMillis(), base * (1L << Math.min(attempt, 30)));
    long half = cap / 2;
    return Duration.ofMillis(
        half + (half > 0 ? ThreadLocalRandom.current().nextLong(half + 1) : 0));
  }

  /** {@code Retry-After} as delta-seconds or an HTTP date, or null. */
  Duration retryAfter(String header) {
    if (header == null || header.isBlank()) {
      return null;
    }
    String v = header.trim();
    if (DIGITS.matcher(v).matches()) {
      try {
        return Duration.ofSeconds(Long.parseLong(v));
      } catch (NumberFormatException e) {
        return Duration.ofDays(1);
      }
    }
    try {
      Instant at = ZonedDateTime.parse(v, DateTimeFormatter.RFC_1123_DATE_TIME).toInstant();
      Duration d = Duration.between(clock.instant(), at);
      return d.isNegative() ? Duration.ZERO : d;
    } catch (DateTimeParseException e) {
      return null;
    }
  }

  private static ManagementApiException apiError(
      int status, JsonNode data, String rawBody, String fallback) {
    int errorCode = (int) Json.num(data, "error_code");
    String code = Json.str(data, "error") != null ? Json.str(data, "error") : "api_error";
    String description = Json.str(data, "error_description");
    String message =
        description != null ? description : Json.str(data, "error") != null ? code : fallback;
    if (errorCode == RATE_LIMIT_ERROR_CODE) {
      code = "rate_limited";
    }
    // The last-owner refusal is a 409 with a plain-text body.
    if (status == 409
        && !data.isObject()
        && rawBody != null
        && rawBody.toLowerCase(Locale.ROOT).contains("last owner")) {
      code = "last_owner";
      message = rawBody.trim();
    }
    return new ManagementApiException(
        status, code, message, errorCode == 0 ? null : errorCode, description, null);
  }

  private static <T> Page<T> page(
      JsonNode data, String field, java.util.function.Function<JsonNode, T> mapper) {
    return new Page<>(Json.objects(data, field, mapper), Json.str(data, "next_cursor"));
  }

  private static Map<String, Object> paging(ListParams params) {
    Map<String, Object> q = new LinkedHashMap<>();
    q.put("limit", params.limit());
    q.put("cursor", params.cursor());
    return q;
  }

  private static Map<String, Object> eventFilters(ListEventsParams p) {
    Map<String, Object> q = new LinkedHashMap<>();
    q.put("event", p.events());
    q.put("tenant_id", p.tenantId());
    q.put("user_id", p.userId());
    q.put("session_id", p.sessionId());
    q.put("status", p.status());
    q.put("email", p.email());
    q.put("search", p.search());
    q.put("from", p.from() == null ? null : p.from().toString());
    q.put("to", p.to() == null ? null : p.to().toString());
    return q;
  }

  private static void requireArray(JsonNode data, String field, String method, String path) {
    JsonNode v = data.get(field);
    if (v == null || !v.isArray()) {
      throw new ManagementApiException(
          200,
          "unexpected_response",
          method + " " + path + " did not return " + field,
          null,
          null,
          null);
    }
  }

  /** An SSOJet object ID: 24 lower-case hex characters. */
  static String id(String value, String name) {
    if (value == null || !ID_PATTERN.matcher(value).matches()) {
      throw new ConfigurationException(name + " must be an SSOJet ID (24 hex characters)");
    }
    return value;
  }

  private static List<String> idList(List<String> values, String name, boolean nonEmpty) {
    if (values == null || (nonEmpty && values.isEmpty())) {
      throw new ConfigurationException(name + " must not be empty");
    }
    return values.stream().map(v -> id(v, name)).toList();
  }

  /**
   * A free-form path segment, percent-encoded so it cannot add segments, a query or a fragment.
   * {@code .} and {@code ..} are refused: URL resolution would climb out of the intended path.
   */
  static String segment(String value, String name) {
    if (value == null || value.isBlank()) {
      throw new ConfigurationException(name + " is required");
    }
    if (value.equals(".") || value.equals("..")) {
      throw new ConfigurationException(name + " is not a valid ID");
    }
    return HttpSupport.encode(value);
  }

  private static ArrayNode strings(List<String> values) {
    ArrayNode a = Json.MAPPER.createArrayNode();
    values.forEach(a::add);
    return a;
  }

  private static void putIfSet(ObjectNode node, String field, String value) {
    if (value != null) {
      node.put(field, value);
    }
  }

  private static <T> T pick(T given, T current) {
    return given != null ? given : current;
  }

  private static ObjectNode person(Person p) {
    ObjectNode n = Json.MAPPER.createObjectNode();
    n.put("email", p.email().trim());
    putIfSet(n, "first_name", p.firstName());
    putIfSet(n, "last_name", p.lastName());
    return n;
  }

  private static String webhookUrl(String value) {
    URI uri;
    try {
      uri = URI.create(Objects.requireNonNull(value, "url"));
    } catch (IllegalArgumentException | NullPointerException e) {
      throw new ConfigurationException("webhook url must be an absolute URL", e);
    }
    if (!"https".equalsIgnoreCase(uri.getScheme()) || uri.getHost() == null) {
      throw new ConfigurationException("webhook url must use https");
    }
    return uri.toString();
  }

  private static List<String> eventNames(List<String> events) {
    if (events == null
        || events.isEmpty()
        || events.stream().anyMatch(e -> e == null || e.isEmpty())) {
      throw new ConfigurationException("webhook events must be a non-empty list of event names");
    }
    return events;
  }

  @Override
  public String toString() {
    return "SSOJetManagement[apiUrl="
        + apiUrl
        + ", clientId="
        + clientId
        + ", clientSecret=[redacted]]";
  }

  /** Builds an {@link SSOJetManagement}. */
  public static final class Builder {
    private String clientId;
    private String clientSecret;
    private String apiUrl;
    private String scope = "sys_owner";
    private Duration timeout = Duration.ofSeconds(15);
    private RetryOptions retry = RetryOptions.none();
    private HttpClient httpClient;
    private Clock clock = Clock.systemUTC();
    private Sleeper sleeper = d -> Thread.sleep(d.toMillis());

    private Builder() {}

    /**
     * Client ID of a machine-to-machine application. Required.
     *
     * @param clientId the client ID
     * @return this builder
     */
    public Builder clientId(String clientId) {
      this.clientId = clientId;
      return this;
    }

    /**
     * Its client secret. Required. Never logged or put in error messages.
     *
     * @param clientSecret the secret
     * @return this builder
     */
    public Builder clientSecret(String clientSecret) {
      this.clientSecret = clientSecret;
      return this;
    }

    /**
     * API base URL. Default {@value SSOJetManagement#DEFAULT_API_URL}. Must use https (http only on
     * localhost).
     *
     * @param apiUrl the base URL
     * @return this builder
     */
    public Builder apiUrl(String apiUrl) {
      this.apiUrl = apiUrl;
      return this;
    }

    /**
     * Token scope: {@code sys_owner} (default), {@code sys_admin}, {@code owner}, {@code admin},
     * {@code read} or {@code write}. Use {@code read} for a read-only client.
     *
     * @param scope the scope
     * @return this builder
     */
    public Builder scope(String scope) {
      this.scope = scope;
      return this;
    }

    /**
     * Per-request timeout. Default 15 s.
     *
     * @param timeout the timeout
     * @return this builder
     */
    public Builder timeout(Duration timeout) {
      this.timeout = timeout;
      return this;
    }

    /**
     * Retry policy. Off by default: a failed request throws at once.
     *
     * @param retry the policy, e.g. {@code RetryOptions.of(2)}
     * @return this builder
     */
    public Builder retry(RetryOptions retry) {
      this.retry = retry;
      return this;
    }

    /**
     * The HTTP client. Default: a new client that does not follow redirects.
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

    Builder sleeper(Sleeper sleeper) {
      this.sleeper = sleeper;
      return this;
    }

    /**
     * Builds the client. No request is made until first use.
     *
     * @return the client
     */
    public SSOJetManagement build() {
      return new SSOJetManagement(this);
    }
  }
}
