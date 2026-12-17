package com.ssojet.management;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.fasterxml.jackson.databind.JsonNode;
import com.github.tomakehurst.wiremock.verification.LoggedRequest;
import com.ssojet.ConfigurationException;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/** Every Management API method: HTTP method, path, query, body and response parsing. */
class ManagementApiTest extends ManagementTestBase {

  LoggedRequest expect(String method, String pathAndQuery) {
    LoggedRequest r = last();
    assertThat(r.getMethod().getName()).isEqualTo(method);
    assertThat(r.getUrl()).isEqualTo("/api/v1" + pathAndQuery);
    return r;
  }

  @Test
  void tenants() {
    respond(
        "{\"tenants\":[{\"id\":\""
            + T
            + "\",\"name\":\"acme\",\"display_name\":\"Acme\",\"domains\":[\"acme.com\",3],\"external_id\":\"x1\",\"metadata\":{\"plan\":\"pro\"}}],\"next_cursor\":\"c2\"}");
    Page<Tenant> page = mgmt.listTenants(new ListTenantsParams(10, "c1", "ac me"));
    expect("GET", "/tenants?client_id=m2m_client&limit=10&cursor=c1&search=ac%20me");
    assertThat(page.nextCursor()).isEqualTo("c2");
    assertThat(page.hasMore()).isTrue();
    Tenant t = page.items().get(0);
    assertThat(t)
        .isEqualTo(new Tenant(T, "acme", "Acme", List.of("acme.com"), "x1", Map.of("plan", "pro")));

    mgmt.listTenants(ListTenantsParams.all());
    expect("GET", "/tenants?client_id=m2m_client");
    mgmt.listTenants(ListTenantsParams.search("a"));
    expect("GET", "/tenants?client_id=m2m_client&search=a");

    respond("{\"id\":\"" + T + "\",\"name\":\"acme\"}");
    assertThat(mgmt.getTenant(T).name()).isEqualTo("acme");
    expect("GET", "/tenants/" + T + "?client_id=m2m_client");

    Tenant created =
        mgmt.createTenant(
            CreateTenantParams.builder(" acme ", List.of("acme.com"))
                .displayName("Acme")
                .externalId("x1")
                .metadata(Map.of("k", "v"))
                .ownerUserIds(List.of(U))
                .build());
    assertThat(created.id()).isEqualTo(T);
    JsonNode b = body(expect("POST", "/tenants?client_id=m2m_client"));
    assertThat(b.toString())
        .isEqualTo(
            "{\"name\":\"acme\",\"domains\":[\"acme.com\"],\"display_name\":\"Acme\",\"external_id\":\"x1\",\"metadata\":{\"k\":\"v\"},\"user_ids\":[\""
                + U
                + "\"]}");
    assertThat(last().getHeader("Content-Type")).isEqualTo("application/json");
    mgmt.createTenant(CreateTenantParams.builder("b", List.of("b.com")).build());
    assertThat(body(last()).toString()).isEqualTo("{\"name\":\"b\",\"domains\":[\"b.com\"]}");
    assertThatThrownBy(
            () -> mgmt.createTenant(CreateTenantParams.builder(" ", List.of("a")).build()))
        .isInstanceOf(ConfigurationException.class);
    assertThatThrownBy(() -> mgmt.createTenant(CreateTenantParams.builder("a", List.of()).build()))
        .hasMessageContaining("domain");
    assertThatThrownBy(
            () ->
                mgmt.createTenant(
                    CreateTenantParams.builder("a", List.of("a.com"))
                        .ownerUserIds(List.of("bad"))
                        .build()))
        .hasMessageContaining("ownerUserIds");

    respond("{\"tenants\":[{\"id\":\"" + T + "\"}]}");
    assertThat(mgmt.listUserTenants(U)).hasSize(1);
    expect("GET", "/users/" + U + "/tenants?client_id=m2m_client");

    respond("{}");
    mgmt.deleteTenant(T);
    expect("DELETE", "/tenants/" + T + "?client_id=m2m_client");
  }

  @Test
  void updateTenantKeepsMetadata() {
    respond("{\"id\":\"" + T + "\",\"name\":\"acme\",\"metadata\":{\"keep\":1}}");
    mgmt.updateTenant(
        T,
        UpdateTenantParams.builder()
            .name(" new ")
            .displayName("D")
            .externalId("e")
            .domains(List.of("x.com"))
            .allowProfilesOutsideTenant(true)
            .build());
    List<LoggedRequest> reqs = apiRequests();
    assertThat(reqs.get(reqs.size() - 2).getMethod().getName()).isEqualTo("GET");
    assertThat(body(expect("PUT", "/tenants/" + T + "?client_id=m2m_client")).toString())
        .isEqualTo(
            "{\"name\":\"new\",\"display_name\":\"D\",\"external_id\":\"e\",\"domains\":[\"x.com\"],\"rules\":{\"allow_profiles_outside_tenant\":true},\"metadata\":{\"keep\":1}}");

    int before = apiRequests().size();
    mgmt.updateTenant(T, UpdateTenantParams.builder().metadata(Map.of("n", 2)).build());
    assertThat(apiRequests()).hasSize(before + 1);
    assertThat(body(last()).toString()).isEqualTo("{\"metadata\":{\"n\":2}}");

    respond("{\"id\":\"" + T + "\"}");
    mgmt.updateTenant(T, UpdateTenantParams.builder().name("n").build());
    assertThat(body(last()).toString()).isEqualTo("{\"name\":\"n\"}");
    assertThatThrownBy(() -> mgmt.updateTenant(T, UpdateTenantParams.builder().build()))
        .hasMessageContaining("nothing to update");
  }

  @Test
  void users() {
    String user =
        "{\"id\":\""
            + U
            + "\",\"email\":\"a@b.c\",\"phone\":\"+1\",\"first_name\":\"A\",\"last_name\":\"B\",\"avatar_url\":\"https://x/a.png\",\"user_metadata\":{\"m\":1},\"identities\":[{\"id\":\"i1\",\"provider\":\"google\",\"first_name\":\"A\",\"last_name\":\"B\",\"created_at\":\"c\",\"modified_at\":\"m\"}],\"source\":\"sso\",\"is_active\":true,\"created_at\":\"t1\",\"modified_at\":\"t2\",\"last_login_at\":\"t3\"}";
    respond("{\"users\":[" + user + ",5],\"next_cursor\":\"\"}");
    Page<User> page = mgmt.listUsers(new ListUsersParams(5, null, "x", "email"));
    expect("GET", "/users?client_id=m2m_client&limit=5&search=x&search_field=email");
    assertThat(page.hasMore()).isFalse();
    User u = page.items().get(0);
    assertThat(u.email()).isEqualTo("a@b.c");
    assertThat(u.isActive()).isTrue();
    assertThat(u.identities().get(0).provider()).isEqualTo("google");
    assertThat(u.userMetadata()).containsEntry("m", 1);
    assertThat(u.lastLoginAt()).isEqualTo("t3");
    mgmt.listUsers(ListUsersParams.search("q").withLimit(3));
    expect("GET", "/users?client_id=m2m_client&limit=3&search=q");

    respond(user);
    mgmt.getUser(U);
    expect("GET", "/users/" + U + "?client_id=m2m_client");

    mgmt.createUser(
        CreateUserParams.builder(" a@b.c ")
            .phone("+1")
            .firstName("A")
            .lastName("B")
            .avatarUrl("https://x")
            .userMetadata(Map.of("m", 1))
            .build());
    assertThat(body(expect("POST", "/users?client_id=m2m_client")).toString())
        .isEqualTo(
            "{\"email\":\"a@b.c\",\"phone\":\"+1\",\"first_name\":\"A\",\"last_name\":\"B\",\"avatar_url\":\"https://x\",\"user_metadata\":{\"m\":1}}");
    assertThatThrownBy(() -> mgmt.createUser(CreateUserParams.builder(" ").build()))
        .hasMessageContaining("email");

    // updateUser reads the user, then sends every field it does not change.
    mgmt.updateUser(U, UpdateUserParams.builder().firstName("Z").isActive(false).build());
    assertThat(body(expect("PUT", "/users/" + U + "?client_id=m2m_client")).toString())
        .isEqualTo(
            "{\"phone\":\"+1\",\"first_name\":\"Z\",\"last_name\":\"B\",\"avatar_url\":\"https://x/a.png\",\"user_metadata\":{\"m\":1},\"is_active\":false}");
    mgmt.updateUser(
        U,
        UpdateUserParams.builder()
            .phone("+2")
            .lastName("L")
            .avatarUrl("https://y")
            .userMetadata(Map.of())
            .build());
    assertThat(body(last()).toString())
        .isEqualTo(
            "{\"phone\":\"+2\",\"first_name\":\"A\",\"last_name\":\"L\",\"avatar_url\":\"https://y\",\"user_metadata\":{}}");
    assertThatThrownBy(() -> mgmt.updateUser(U, UpdateUserParams.builder().build()))
        .hasMessageContaining("nothing to update");

    respond("{}");
    mgmt.deleteUser(U);
    expect("DELETE", "/users/" + U + "?client_id=m2m_client");
  }

  @Test
  void userRolesPermissionsMethodsAndLogs() {
    respond(
        "{\"roles\":[{\"id\":\""
            + R
            + "\",\"name\":\"admin\",\"permission_ids\":[\""
            + P
            + "\"]}]}");
    assertThat(mgmt.listUserRoles(U).get(0).permissionIds()).containsExactly(P);
    expect("GET", "/users/" + U + "/roles?client_id=m2m_client");

    // SSOJet answers these endpoints with tenants today: refuse rather than return [].
    respond("{\"tenants\":[]}");
    assertThatThrownBy(() -> mgmt.listUserRoles(U))
        .isInstanceOf(ManagementApiException.class)
        .hasFieldOrPropertyWithValue("code", "unexpected_response")
        .hasMessageContaining("roles");
    assertThatThrownBy(() -> mgmt.listUserPermissions(U)).hasMessageContaining("permissions");

    respond("{\"permissions\":[{\"id\":\"" + P + "\",\"name\":\"read\",\"is_active\":false}]}");
    Permission perm = mgmt.listUserPermissions(U).get(0);
    assertThat(perm.isActive()).isFalse();
    expect("GET", "/users/" + U + "/permissions?client_id=m2m_client");

    respond("{\"id\":\"" + U + "\"}");
    mgmt.assignUserRoles(U, I, List.of("admin"));
    assertThat(body(expect("PUT", "/users/" + U + "/roles?client_id=m2m_client")).toString())
        .isEqualTo("{\"tenant_id\":\"" + I + "\",\"role_ids\":[\"admin\"]}");
    assertThatThrownBy(() -> mgmt.assignUserRoles(U, I, List.of()))
        .hasMessageContaining("roleKeys");

    respond(
        "{\"authenticators\":[{\"authenticator_id\":\"a1\",\"authenticator_type\":\"passkeys\",\"authenticator_channel\":\"web\",\"is_verified\":true,\"is_enabled\":true,\"created_at\":\"c\",\"last_auth_at\":\"l\",\"passkeys\":[{\"Name\":\"Mac\",\"SignCount\":3,\"LastUsedAt\":\"u\",\"CreatedAt\":\"c\"},{\"name\":\"Phone\",\"sign_count\":1,\"last_used_at\":\"u2\",\"created_at\":\"c2\"}]},{\"authenticator_type\":\"totp\"}]}");
    List<AuthenticationMethod> methods = mgmt.listUserAuthenticationMethods(U);
    expect("GET", "/users/" + U + "/authentication-methods?client_id=m2m_client");
    assertThat(methods.get(0).passkeys())
        .containsExactly(
            new AuthenticationMethod.Passkey("Mac", 3, "u", "c"),
            new AuthenticationMethod.Passkey("Phone", 1, "u2", "c2"));
    assertThat(methods.get(1).passkeys()).isNull();
    assertThat(methods.get(1).isEnabled()).isFalse();

    respond(
        "{\"audit_logs\":[{\"event\":\"login\",\"ip_address\":\"1.2.3.4\",\"country\":\"IN\",\"city\":\"Pune\",\"user_agent\":\"ua\",\"name\":\"n\",\"os\":\"mac\",\"device\":\"d\",\"created_at\":\"t\"}]}");
    assertThat(mgmt.listUserAuditLogs(U))
        .containsExactly(
            new AuditLogEntry("login", "1.2.3.4", "IN", "Pune", "ua", "n", "mac", "d", "t"));
    expect("GET", "/users/" + U + "/audit/logs?client_id=m2m_client&event=login");
  }

  @Test
  void members() {
    String members =
        "{\"users\":["
            + "{\"id\":\""
            + U
            + "\",\"email\":\"a@b.c\",\"first_name\":\"A\",\"last_name\":\"B\",\"last_login_at\":\"l\",\"created_at\":\"c\",\"tenants\":[{\"tenant_id\":\"other\",\"status\":\"pending\"},{\"tenant_id\":\""
            + T
            + "\",\"status\":\"active\",\"roles\":[{\"role_id\":\""
            + R
            + "\",\"role_name\":\" Owner \"}]}]},"
            + "{\"id\":\""
            + U
            + "\"},"
            + "{\"id\":\""
            + P
            + "\",\"status\":\"pending\",\"tenants\":[{\"tenant_id\":\""
            + T
            + "\",\"roles\":[{\"role_id\":\""
            + R
            + "\",\"role_name\":\"admin\"}]}]},"
            + "{\"id\":\""
            + D
            + "\",\"tenants\":[{\"tenant_id\":\""
            + T
            + "\",\"status\":\"active\",\"roles\":[{\"role_id\":\""
            + R
            + "\",\"role_name\":\"member\"}]}]},"
            + "{\"id\":\""
            + W
            + "\"}"
            + "]}";
    respond(members);
    List<Member> list = mgmt.listMembers(T, 20);
    expect("GET", "/tenants/" + T + "/users/list?client_id=m2m_client&limit=20");
    assertThat(list).extracting(Member::id).containsExactly(U, P, D, W);
    assertThat(list.get(0).roles()).containsExactly(new MemberRole(R, " Owner "));
    assertThat(list.get(0).status()).isEqualTo("active");
    assertThat(list.get(1).status()).isEqualTo("pending");
    assertThat(list.get(3).status()).isEqualTo("active");
    assertThat(list.get(3).roles()).isEmpty();

    assertThat(mgmt.isTenantAdmin(T, U)).isTrue();
    expect("GET", "/tenants/" + T + "/users/list?client_id=m2m_client&limit=50");
    assertThat(mgmt.isTenantAdmin(T, P)).isFalse(); // pending invitation
    assertThat(mgmt.isTenantAdmin(T, D)).isFalse(); // member role only
    assertThat(mgmt.isTenantAdmin(T, I)).isFalse(); // not a member
    assertThat(mgmt.getMemberRoles(T, I)).isEmpty();
    assertThat(mgmt.getMemberRoles(T, U)).hasValueSatisfying(r -> assertThat(r).hasSize(1));

    respond("{\"roles\":[{\"id\":\"" + R + "\",\"name\":\"owner\",\"permission_ids\":[]}]}");
    assertThat(mgmt.listMemberRoles(T, U).get(0).permissionIds()).isEmpty();
    expect("GET", "/tenants/" + T + "/users/" + U + "/roles?client_id=m2m_client");

    respond("{}");
    mgmt.assignMemberRoles(T, U, List.of(R));
    assertThat(
            body(expect("POST", "/tenants/" + T + "/users/" + U + "/roles?client_id=m2m_client"))
                .toString())
        .isEqualTo("{\"role_ids\":[\"" + R + "\"]}");
    mgmt.addMembers(T, List.of(U, P));
    assertThat(body(expect("POST", "/tenants/" + T + "/users?client_id=m2m_client")).toString())
        .isEqualTo("{\"user_ids\":[\"" + U + "\",\"" + P + "\"]}");
    mgmt.removeMembers(T, List.of(U));
    assertThat(body(expect("DELETE", "/tenants/" + T + "/users?client_id=m2m_client")).toString())
        .isEqualTo("{\"user_ids\":[\"" + U + "\"]}");
    assertThatThrownBy(() -> mgmt.addMembers(T, List.of())).hasMessageContaining("userIds");
    assertThatThrownBy(() -> mgmt.assignMemberRoles(T, U, null)).hasMessageContaining("roleIds");
  }

  @Test
  void roles() {
    respond(
        "{\"roles\":[{\"id\":\""
            + R
            + "\",\"name\":\"admin\",\"description\":\"d\",\"permission_ids\":[\"x\"]},{\"id\":\"r2\",\"is_active\":false}]}");
    List<Role> roles = mgmt.listRoles(ListParams.firstPage());
    expect("GET", "/roles?client_id=m2m_client&limit=50");
    assertThat(roles.get(0)).isEqualTo(new Role(R, "admin", "d", true, null));
    assertThat(roles.get(1).isActive()).isFalse();
    mgmt.listRoles(ListParams.limit(5).withCursor("c"));
    expect("GET", "/roles?client_id=m2m_client&limit=5&cursor=c");

    respond("{\"id\":\"" + R + "\",\"name\":\"admin\",\"permission_ids\":[\"" + P + "\"]}");
    assertThat(mgmt.getRole(R).permissionIds()).containsExactly(P);
    expect("GET", "/roles/" + R + "?client_id=m2m_client");

    mgmt.createRole(new CreateRoleParams(" Editor ", "Edits", List.of(P)));
    assertThat(body(expect("POST", "/roles?client_id=m2m_client")).toString())
        .isEqualTo(
            "{\"name\":\"Editor\",\"description\":\"Edits\",\"permission_ids\":[\"" + P + "\"]}");
    mgmt.createRole(CreateRoleParams.of("x"));
    assertThat(body(last()).toString()).isEqualTo("{\"name\":\"x\"}");
    assertThatThrownBy(() -> mgmt.createRole(CreateRoleParams.of(""))).hasMessageContaining("name");

    mgmt.updateRole(R, new UpdateRoleParams(" n ", "d", List.of()));
    assertThat(body(expect("PUT", "/roles/" + R + "?client_id=m2m_client")).toString())
        .isEqualTo("{\"name\":\"n\",\"description\":\"d\",\"permission_ids\":[]}");
    assertThatThrownBy(() -> mgmt.updateRole(R, new UpdateRoleParams(null, null, null)))
        .hasMessageContaining("nothing to update");

    mgmt.assignRolePermissions(R, List.of(P));
    assertThat(body(expect("PUT", "/roles/assignpermission?client_id=m2m_client")).toString())
        .isEqualTo("{\"id\":\"" + R + "\",\"permission_ids\":[\"" + P + "\"]}");
    mgmt.assignRolePermissions(R, List.of());
    assertThat(body(last()).toString()).isEqualTo("{\"id\":\"" + R + "\",\"permission_ids\":[]}");
    assertThatThrownBy(() -> mgmt.assignRolePermissions(R, null))
        .isInstanceOf(ConfigurationException.class);

    respond("{}");
    mgmt.deleteRole(R);
    expect("DELETE", "/roles/" + R + "?client_id=m2m_client");
  }

  @Test
  void permissions() {
    respond("{\"permissions\":[{\"id\":\"" + P + "\",\"name\":\"read\"}],\"next_cursor\":\"n\"}");
    Page<Permission> page = mgmt.listPermissions(new ListParams(10, null));
    expect("GET", "/permissions?client_id=m2m_client&limit=10");
    assertThat(page.items().get(0)).isEqualTo(new Permission(P, "read", null, true));

    respond("{\"id\":\"" + P + "\",\"name\":\"read\"}");
    mgmt.getPermission(P);
    expect("GET", "/permissions/" + P + "?client_id=m2m_client");
    mgmt.createPermission(" read ", "Reads");
    assertThat(body(expect("POST", "/permissions?client_id=m2m_client")).toString())
        .isEqualTo("{\"name\":\"read\",\"description\":\"Reads\"}");
    assertThatThrownBy(() -> mgmt.createPermission(null, null)).hasMessageContaining("name");
    mgmt.updatePermission(P, new UpdatePermissionParams(" w ", "d", false));
    assertThat(body(expect("PUT", "/permissions/" + P + "?client_id=m2m_client")).toString())
        .isEqualTo("{\"name\":\"w\",\"description\":\"d\",\"is_active\":false}");
    assertThatThrownBy(() -> mgmt.updatePermission(P, new UpdatePermissionParams(null, null, null)))
        .hasMessageContaining("nothing to update");
    respond("{}");
    mgmt.deletePermission(P);
    expect("DELETE", "/permissions/" + P + "?client_id=m2m_client");
  }

  @Test
  void directories() {
    respond(
        "{\"directories\":[{\"id\":\""
            + D
            + "\",\"tenant_id\":\""
            + T
            + "\",\"name\":\"Okta\",\"provider\":\"okta\",\"status\":\"active\",\"scim_base_url\":\"https://scim\",\"scim_tokens\":[{\"token\":\"SECRET_SCIM\",\"expires_at\":\"e\",\"is_active\":true}],\"last_sync_time\":\"s\",\"token_rotation\":{\"enabled\":true,\"interval\":30,\"last_rotation\":\"r\"},\"default_role\":{\"role_id\":\""
            + R
            + "\",\"role_name\":\"member\",\"key\":\"member\"},\"group_role_mappings\":[{\"group_name\":\"Eng\",\"role_id\":\""
            + R
            + "\"}],\"created_at\":\"c\",\"updated_at\":\"u\"}]}");
    Page<Directory> page = mgmt.listDirectories(T, ListParams.firstPage());
    expect("GET", "/tenants/" + T + "/directories?client_id=m2m_client");
    Directory d = page.items().get(0);
    assertThat(d.toString()).doesNotContain("SECRET_SCIM");
    assertThat(d.scimTokens()).containsExactly(new Directory.ScimTokenInfo("e", true));
    assertThat(d.tokenRotation()).isEqualTo(new Directory.TokenRotation(true, 30, "r"));
    assertThat(d.defaultRole()).isEqualTo(new Directory.DefaultRole(R, "member", "member"));
    assertThat(d.groupRoleMappings()).containsExactly(new Directory.GroupRoleMapping("Eng", R));

    respond("{\"id\":\"" + D + "\",\"provider\":\"okta\"}");
    Directory bare = mgmt.getDirectory(T, D);
    expect("GET", "/tenants/" + T + "/directories/" + D + "?client_id=m2m_client");
    assertThat(bare.tokenRotation()).isNull();
    assertThat(bare.defaultRole()).isNull();

    String user =
        "{\"id\":\"scim-1\",\"directory_id\":\""
            + D
            + "\",\"userName\":\"jane\",\"active\":true,\"displayName\":\"Jane\",\"name\":{\"formatted\":\"Jane D\",\"givenName\":\"Jane\",\"familyName\":\"D\",\"middleName\":\"M\"},\"emails\":[{\"value\":\"j@x\",\"type\":\"work\",\"primary\":true,\"display\":\"J\"}],\"groups\":[{\"value\":\"g1\"}],\"roles\":[{\"role_id\":\""
            + R
            + "\",\"role_name\":\"m\",\"key\":\"k\"}],\"title\":\"Eng\",\"locale\":\"en\",\"timezone\":\"UTC\",\"raw_attributes\":{\"a\":1}}";
    respond("{\"users\":[" + user + "],\"next_cursor\":\"n\"}");
    Page<DirectoryUser> users = mgmt.listDirectoryUsers(T, D, ListParams.limit(2));
    expect("GET", "/tenants/" + T + "/directories/" + D + "/users?client_id=m2m_client&limit=2");
    DirectoryUser du = users.items().get(0);
    assertThat(du.name()).isEqualTo(new DirectoryUser.Name("Jane D", "Jane", "D", "M"));
    assertThat(du.emails())
        .containsExactly(new DirectoryUser.ScimMultiValue("j@x", "work", true, "J"));
    assertThat(du.groups().get(0).primary()).isNull();
    assertThat(du.roles()).containsExactly(new DirectoryUser.DirectoryRole(R, "m", "k"));
    assertThat(du.rawAttributes()).containsEntry("a", 1);

    respond(user);
    mgmt.getDirectoryUser(T, D, "a/b?c#d");
    expect(
        "GET", "/tenants/" + T + "/directories/" + D + "/users/a%2Fb%3Fc%23d?client_id=m2m_client");
    assertThatThrownBy(() -> mgmt.getDirectoryUser(T, D, "..")).hasMessageContaining("not a valid");
    assertThatThrownBy(() -> mgmt.getDirectoryUser(T, D, ".")).hasMessageContaining("not a valid");
    assertThatThrownBy(() -> mgmt.getDirectoryUser(T, D, " ")).hasMessageContaining("required");

    respond(
        "{\"groups\":[{\"id\":\"g1\",\"directory_id\":\""
            + D
            + "\",\"tenant_id\":\""
            + T
            + "\",\"displayName\":\"Eng\",\"externalId\":\"x\",\"raw_attributes\":{}}]}");
    assertThat(mgmt.listDirectoryGroups(T, D, 5).get(0).displayName()).isEqualTo("Eng");
    expect("GET", "/tenants/" + T + "/directories/" + D + "/groups?client_id=m2m_client&limit=5");
    mgmt.listDirectoryGroups(T, D, null);
    expect("GET", "/tenants/" + T + "/directories/" + D + "/groups?client_id=m2m_client");
    respond("{\"id\":\"g 1\",\"displayName\":\"Eng\"}");
    mgmt.getDirectoryGroup(T, D, "g 1");
    expect("GET", "/tenants/" + T + "/directories/" + D + "/groups/g%201?client_id=m2m_client");
  }

  @Test
  void adminPortal() {
    respond(
        "{\"admin_sso_portal_url\":\"https://portal\",\"admin_session_token\":\"ADMIN_TOKEN\",\"expiry_time\":\"e\"}");
    AdminSession s = mgmt.createAdminSession(T, "2day");
    assertThat(
            body(expect("POST", "/tenants/" + T + "/admin-session?client_id=m2m_client"))
                .toString())
        .isEqualTo("{\"duration\":\"2day\"}");
    assertThat(s.sessionToken()).isEqualTo("ADMIN_TOKEN");
    assertThat(s.toString()).doesNotContain("ADMIN_TOKEN");
    mgmt.createAdminSession(T, null);
    assertThat(body(last()).toString()).isEqualTo("{\"duration\":\"1hour\"}");
    for (String bad : List.of("1h", "7d", "0day", "10000hour", "1 day")) {
      assertThatThrownBy(() -> mgmt.createAdminSession(T, bad)).hasMessageContaining("duration");
    }
    mgmt.getAdminSession(T);
    expect("GET", "/tenants/" + T + "/admin-session?client_id=m2m_client");
    mgmt.generatePortalLink(T);
    expect("GET", "/tenants/" + T + "/portal/generate_link?client_id=m2m_client");
    respond("{}");
    mgmt.deleteAdminSession(T);
    expect("DELETE", "/tenants/" + T + "/admin-session?client_id=m2m_client");
    assertThat(mgmt.getAdminSession(T).toString()).contains("sessionToken=,");
  }

  @Test
  void webhooks() {
    String hook =
        "{\"id\":\""
            + W
            + "\",\"url\":\"https://h.test/x\",\"secret\":\"whsec_1\",\"events\":[\"user.created\"],\"status\":\"active\",\"is_active\":true,\"created_at\":\"c\",\"updated_at\":\"u\"}";
    respond("{\"webhooks\":[" + hook + "]}");
    List<Webhook> hooks = mgmt.listWebhooks();
    expect("GET", "/project/webhooks?client_id=m2m_client");
    assertThat(hooks.get(0).secret()).isEqualTo("whsec_1");
    assertThat(hooks.get(0).toString()).doesNotContain("whsec_1");

    respond(hook);
    mgmt.createWebhook("https://h.test/x", List.of("user.created"));
    assertThat(body(expect("POST", "/project/webhooks?client_id=m2m_client")).toString())
        .isEqualTo("{\"url\":\"https://h.test/x\",\"events\":[\"user.created\"]}");
    assertThatThrownBy(() -> mgmt.createWebhook("http://h.test", List.of("a")))
        .hasMessageContaining("https");
    assertThatThrownBy(() -> mgmt.createWebhook("not a url", List.of("a")))
        .isInstanceOf(ConfigurationException.class);
    assertThatThrownBy(() -> mgmt.createWebhook(null, List.of("a")))
        .isInstanceOf(ConfigurationException.class);
    assertThatThrownBy(() -> mgmt.createWebhook("https://h.test", List.of()))
        .hasMessageContaining("events");
    assertThatThrownBy(() -> mgmt.createWebhook("https://h.test", java.util.Arrays.asList("a", "")))
        .hasMessageContaining("events");

    respond("{\"webhooks\":[" + hook + "]," + hook.substring(1));
    mgmt.updateWebhook(W, new UpdateWebhookParams(null, List.of("user.deleted"), null));
    assertThat(body(expect("PUT", "/project/webhooks/" + W + "?client_id=m2m_client")).toString())
        .isEqualTo(
            "{\"url\":\"https://h.test/x\",\"events\":[\"user.deleted\"],\"status\":\"active\"}");
    mgmt.updateWebhook(W, new UpdateWebhookParams("https://new.test", null, "inactive"));
    assertThat(body(last()).toString())
        .isEqualTo(
            "{\"url\":\"https://new.test\",\"events\":[\"user.created\"],\"status\":\"inactive\"}");
    assertThatThrownBy(() -> mgmt.updateWebhook(W, new UpdateWebhookParams(null, null, null)))
        .hasMessageContaining("nothing to update");
    assertThatThrownBy(
            () -> mgmt.updateWebhook(I, new UpdateWebhookParams("https://x", null, null)))
        .isInstanceOf(ManagementApiException.class)
        .hasFieldOrPropertyWithValue("code", "webhook_not_found");

    respond(
        "{\"success\":true,\"event\":\"user.created\",\"event_id\":\"e1\",\"status_code\":200,\"status\":\"delivered\",\"response_body\":\"ok\",\"duration_ms\":12}");
    WebhookTestResult r = mgmt.testWebhook(W, "user.created");
    assertThat(
            body(expect("POST", "/project/webhooks/" + W + "/test?client_id=m2m_client"))
                .toString())
        .isEqualTo("{\"event\":\"user.created\"}");
    assertThat(r)
        .isEqualTo(
            new WebhookTestResult(true, "user.created", "e1", 200, "delivered", "ok", 12, null));
    mgmt.testWebhook(W, null);
    assertThat(last().getBodyAsString()).isEmpty();
    respond("{}");
    mgmt.deleteWebhook(W);
    expect("DELETE", "/project/webhooks/" + W + "?client_id=m2m_client");
  }

  @Test
  void events() {
    String event =
        "{\"id\":\"ev1\",\"name\":\"user.login\",\"summary\":\"s\",\"session_id\":\"sid\",\"data\":{\"k\":\"v\"},\"context\":{\"client_id\":\"c\",\"ip_address\":\"ip\",\"user_agent\":\"ua\",\"country\":\"IN\",\"city\":\"Pune\"},\"created_at\":\"t\"}";
    respond("{\"events\":[" + event + ",{\"id\":\"ev2\"}],\"next_cursor\":\"n\"}");
    Page<AuditEvent> page =
        mgmt.listEvents(
            ListEventsParams.builder()
                .events("user.login", "user.logout")
                .tenantId(T)
                .userId(U)
                .sessionId("s")
                .status("failed")
                .email("a+b@c.d")
                .search("x y")
                .from(Instant.parse("2026-01-01T00:00:00Z"))
                .to(Instant.parse("2026-02-01T00:00:00Z"))
                .limit(10)
                .cursor("c")
                .build());
    expect(
        "GET",
        "/events?client_id=m2m_client&event=user.login&event=user.logout&tenant_id="
            + T
            + "&user_id="
            + U
            + "&session_id=s&status=failed&email=a%2Bb%40c.d&search=x%20y&from=2026-01-01T00%3A00%3A00Z&to=2026-02-01T00%3A00%3A00Z&limit=10&cursor=c");
    AuditEvent e = page.items().get(0);
    assertThat(e.context()).isEqualTo(new AuditEvent.Context("c", "ip", "ua", "IN", "Pune"));
    assertThat(e.data()).containsEntry("k", "v");
    assertThat(page.items().get(1).data()).isEmpty();
    assertThat(page.items().get(1).context().clientId()).isNull();

    respond(event);
    mgmt.getEvent("ev/1");
    expect("GET", "/events/ev%2F1?client_id=m2m_client");

    wm.stubFor(
        com.github.tomakehurst.wiremock.client.WireMock.any(
                com.github.tomakehurst.wiremock.client.WireMock.anyUrl())
            .atPriority(5)
            .willReturn(
                com.github.tomakehurst.wiremock.client.WireMock.ok("id,name\nev1,user.login\n")
                    .withHeader("Content-Type", "text/csv")));
    String csv =
        mgmt.exportEvents(ListEventsParams.builder().events("user.login").limit(5).build());
    expect("GET", "/events/export?client_id=m2m_client&event=user.login");
    assertThat(csv).isEqualTo("id,name\nev1,user.login\n");
  }

  @Test
  void invitations() {
    String created =
        "{\"invitation_id\":\""
            + I
            + "\",\"tenant_id\":\""
            + T
            + "\",\"invitee\":{\"email\":\"new@x.y\"},\"role_ids\":[\""
            + R
            + "\"],\"expires_at\":\"e\",\"send_invitation_email\":true,\"invitation_url\":\"https://accept?token=SECRET_LINK\"}";
    respond(created);
    CreatedInvitation inv =
        mgmt.inviteMember(
            T,
            InviteMemberParams.builder(
                    new Person(" new@x.y ", "N", "X"), Person.of("boss@x.y"), List.of(R))
                .expiresInMinutes(60)
                .build());
    assertThat(
            body(expect("POST", "/tenants/" + T + "/invitations?client_id=m2m_client")).toString())
        .isEqualTo(
            "{\"invitee\":{\"email\":\"new@x.y\",\"first_name\":\"N\",\"last_name\":\"X\"},\"inviter\":{\"email\":\"boss@x.y\"},\"role_ids\":[\""
                + R
                + "\"],\"expire_in_minutes\":60,\"send_invitation_email\":true}");
    assertThat(inv.email()).isEqualTo("new@x.y");
    assertThat(inv.emailSent()).isTrue();
    assertThat(inv.invitationUrl()).contains("SECRET_LINK");
    assertThat(inv.toString()).doesNotContain("SECRET_LINK");
    mgmt.inviteMember(
        T,
        InviteMemberParams.builder(Person.of("a@b.c"), Person.of("d@e.f"), List.of(R))
            .sendEmail(false)
            .build());
    assertThat(body(last()).get("send_invitation_email").booleanValue()).isFalse();
    assertThatThrownBy(
            () ->
                mgmt.inviteMember(
                    T, InviteMemberParams.builder(null, Person.of("a@b.c"), List.of(R)).build()))
        .hasMessageContaining("invitee");
    assertThatThrownBy(
            () ->
                mgmt.inviteMember(
                    T,
                    InviteMemberParams.builder(Person.of("a@b.c"), Person.of(" "), List.of(R))
                        .build()))
        .hasMessageContaining("inviter");
    assertThatThrownBy(
            () ->
                mgmt.inviteMember(
                    T,
                    InviteMemberParams.builder(Person.of("a@b.c"), Person.of("d@e.f"), List.of())
                        .build()))
        .hasMessageContaining("roleIds");

    respond(
        "{\"invitation\":[{\"id\":\""
            + I
            + "\",\"email\":\"a@b.c\",\"roles\":[{\"role_id\":\""
            + R
            + "\",\"role_name\":\"admin\"}],\"status\":\"pending\",\"created_at\":\"c\"}],\"next_cursor\":\"n\"}");
    Page<Invitation> page = mgmt.listInvitations(T, ListParams.firstPage());
    expect("GET", "/tenants/" + T + "/invitations?client_id=m2m_client&status=pending&limit=50");
    assertThat(page.items().get(0).roles()).containsExactly(new MemberRole(R, "admin"));
    respond("{\"invitations\":[{\"id\":\"" + I + "\"}]}");
    assertThat(mgmt.listInvitations(T, ListParams.limit(3)).items()).hasSize(1);

    respond(created);
    mgmt.resendInvitation(T, I);
    assertThat(
            body(expect("POST", "/tenants/" + T + "/invitations/resend?client_id=m2m_client"))
                .toString())
        .isEqualTo("{\"invitation_id\":\"" + I + "\"}");

    respond(
        "{\"accepted\":true,\"invitation_id\":\""
            + I
            + "\",\"tenant_id\":\""
            + T
            + "\",\"status\":\"accepted\",\"login_url\":\"https://login\",\"email\":\"a@b.c\",\"member_name\":\"A\",\"tenant_name\":\"Acme\"}");
    AcceptedInvitation acc = mgmt.acceptInvitation(T, I, "tok");
    LoggedRequest r = expect("POST", "/tenants/" + T + "/invitations/accept");
    // Public endpoint: no bearer token, no client_id.
    assertThat(r.containsHeader("Authorization")).isFalse();
    assertThat(body(r).toString())
        .isEqualTo("{\"invitation_id\":\"" + I + "\",\"invitation_token\":\"tok\"}");
    assertThat(acc)
        .isEqualTo(
            new AcceptedInvitation(true, I, T, "accepted", "https://login", "a@b.c", "A", "Acme"));
    assertThatThrownBy(() -> mgmt.acceptInvitation(T, I, ""))
        .hasMessageContaining("invitationToken");

    respond("{}");
    mgmt.revokeInvitation(T, I);
    expect("DELETE", "/tenants/" + T + "/invitations?client_id=m2m_client&invitation_id=" + I);
  }

  @Test
  void validatesIdsBeforeAnyRequest() {
    for (String bad :
        new String[] {null, "", "../x", "AAAAAAAAAAAAAAAAAAAAAAAA", "a".repeat(23), T + "/x"}) {
      assertThatThrownBy(() -> mgmt.getTenant(bad))
          .isInstanceOf(ConfigurationException.class)
          .hasMessageContaining("tenantId");
    }
    assertThatThrownBy(() -> mgmt.iterateDirectories("bad", ListParams.firstPage()))
        .hasMessageContaining("tenantId");
    assertThatThrownBy(() -> mgmt.iterateDirectoryUsers(T, "bad", ListParams.firstPage()))
        .hasMessageContaining("directoryId");
    assertThatThrownBy(() -> mgmt.iterateInvitations("bad", ListParams.firstPage()))
        .hasMessageContaining("tenantId");
    assertThat(apiRequests()).isEmpty();
    assertThat(tokenRequests()).isEmpty();
  }
}
