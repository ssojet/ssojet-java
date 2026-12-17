package com.ssojet.management;

import java.util.List;

/**
 * Changes to a role; null fields are not changed.
 *
 * @param name new name, or null
 * @param description new description, or null
 * @param permissionIds replaces the permissions ({@code List.of()} removes them all), or null
 */
public record UpdateRoleParams(String name, String description, List<String> permissionIds) {}
