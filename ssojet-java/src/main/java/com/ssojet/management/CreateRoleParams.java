package com.ssojet.management;

import java.util.List;

/**
 * A new role.
 *
 * @param name unique name; SSOJet stores it lower-cased
 * @param description the description, or null
 * @param permissionIds permission IDs, or null
 */
public record CreateRoleParams(String name, String description, List<String> permissionIds) {
  /**
   * A role with only a name.
   *
   * @param name the name
   * @return the params
   */
  public static CreateRoleParams of(String name) {
    return new CreateRoleParams(name, null, null);
  }
}
