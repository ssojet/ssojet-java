package com.ssojet.management;

/**
 * Paging and search of users.
 *
 * @param limit page size 1-500, or null for SSOJet's default (10)
 * @param cursor the cursor, or null for the first page
 * @param search case-insensitive substring, or null
 * @param searchField the field {@code search} applies to ({@code id}, {@code email}, {@code
 *     first_name}, {@code last_name}, {@code name}), or null for email, names and ID
 */
public record ListUsersParams(Integer limit, String cursor, String search, String searchField) {
  /**
   * The first page of every user.
   *
   * @return the params
   */
  public static ListUsersParams all() {
    return new ListUsersParams(null, null, null, null);
  }

  /**
   * Users matching a search in any field.
   *
   * @param search the search text
   * @return the params
   */
  public static ListUsersParams search(String search) {
    return new ListUsersParams(null, null, search, null);
  }

  /**
   * The same filter at another cursor.
   *
   * @param cursor the cursor
   * @return new params
   */
  public ListUsersParams withCursor(String cursor) {
    return new ListUsersParams(limit, cursor, search, searchField);
  }

  /**
   * The same filter with another page size.
   *
   * @param limit the page size
   * @return new params
   */
  public ListUsersParams withLimit(Integer limit) {
    return new ListUsersParams(limit, cursor, search, searchField);
  }
}
