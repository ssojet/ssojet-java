package com.ssojet.management;

/**
 * Changes to a permission; null fields are not changed.
 *
 * @param name new name, or null
 * @param description new description, or null
 * @param isActive new state, or null
 */
public record UpdatePermissionParams(String name, String description, Boolean isActive) {}
