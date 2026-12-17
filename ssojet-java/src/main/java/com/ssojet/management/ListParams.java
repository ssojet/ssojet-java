package com.ssojet.management;

/**
 * Paging of a list. A null limit uses the API's default; {@code cursor} is the {@link
 * Page#nextCursor()} of the previous page.
 *
 * @param limit page size, or null
 * @param cursor the cursor, or null for the first page
 */
public record ListParams(Integer limit, String cursor) {
  /**
   * The first page with the API's default size.
   *
   * @return the params
   */
  public static ListParams firstPage() {
    return new ListParams(null, null);
  }

  /**
   * The first page with a given size.
   *
   * @param limit the page size
   * @return the params
   */
  public static ListParams limit(int limit) {
    return new ListParams(limit, null);
  }

  /**
   * The same size, at another cursor.
   *
   * @param cursor the cursor
   * @return new params
   */
  public ListParams withCursor(String cursor) {
    return new ListParams(limit, cursor);
  }
}
