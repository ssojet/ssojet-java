package com.ssojet.management;

/**
 * Paging and search of tenants.
 *
 * @param limit page size 1-500, or null for 50
 * @param cursor the cursor, or null for the first page
 * @param search case-insensitive search, or null
 */
public record ListTenantsParams(Integer limit, String cursor, String search) {
  /**
   * The first page of every tenant.
   *
   * @return the params
   */
  public static ListTenantsParams all() {
    return new ListTenantsParams(null, null, null);
  }

  /**
   * The first page of tenants matching a search.
   *
   * @param search the search text
   * @return the params
   */
  public static ListTenantsParams search(String search) {
    return new ListTenantsParams(null, null, search);
  }

  /**
   * The same filter at another cursor.
   *
   * @param cursor the cursor
   * @return new params
   */
  public ListTenantsParams withCursor(String cursor) {
    return new ListTenantsParams(limit, cursor, search);
  }
}
