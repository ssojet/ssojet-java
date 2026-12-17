package com.ssojet.management;

import java.util.HashSet;
import java.util.Iterator;
import java.util.NoSuchElementException;
import java.util.Set;
import java.util.Spliterator;
import java.util.Spliterators;
import java.util.function.Function;
import java.util.stream.Stream;
import java.util.stream.StreamSupport;

/**
 * Every item of a cursor-paged list, fetching pages lazily as you iterate. Each call to {@link
 * #iterator()} starts again from the first page. Iteration stops if the API repeats a cursor, which
 * would otherwise loop forever.
 *
 * <pre>{@code
 * for (User user : management.iterateUsers(ListUsersParams.builder().search("acme").build())) {
 *   ...
 * }
 * }</pre>
 *
 * @param <T> the item type
 */
public final class PageIterable<T> implements Iterable<T> {
  private final Function<String, Page<T>> fetch;

  PageIterable(Function<String, Page<T>> fetch) {
    this.fetch = fetch;
  }

  @Override
  public Iterator<T> iterator() {
    return new Iterator<>() {
      private final Set<String> seen = new HashSet<>();
      private Iterator<T> page;
      private String cursor;
      private boolean last;

      @Override
      public boolean hasNext() {
        while (page == null || !page.hasNext()) {
          if (last) {
            return false;
          }
          Page<T> next = fetch.apply(cursor);
          page = next.items().iterator();
          cursor = next.nextCursor();
          if (cursor == null || !seen.add(cursor)) {
            last = true;
          }
        }
        return true;
      }

      @Override
      public T next() {
        if (!hasNext()) {
          throw new NoSuchElementException();
        }
        return page.next();
      }
    };
  }

  /**
   * The items as a sequential, lazy stream.
   *
   * @return the stream
   */
  public Stream<T> stream() {
    return StreamSupport.stream(
        Spliterators.spliteratorUnknownSize(iterator(), Spliterator.ORDERED), false);
  }
}
