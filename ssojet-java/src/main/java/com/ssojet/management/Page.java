package com.ssojet.management;

import java.util.List;

/**
 * One page of a list.
 *
 * @param items the items on this page
 * @param nextCursor pass as {@code cursor} for the next page; null on the last page
 * @param <T> the item type
 */
public record Page<T>(List<T> items, String nextCursor) {
  /**
   * Copies the items.
   *
   * @param items the items
   * @param nextCursor the next cursor
   */
  public Page {
    items = List.copyOf(items);
  }

  /**
   * Whether another page follows.
   *
   * @return true when {@link #nextCursor()} is set
   */
  public boolean hasMore() {
    return nextCursor != null;
  }
}
