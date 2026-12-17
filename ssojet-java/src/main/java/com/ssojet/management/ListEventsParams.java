package com.ssojet.management;

import java.time.Instant;
import java.util.List;

/**
 * Filters and paging of the event log. Build with {@link #builder()}.
 *
 * @param events event names; matches any of them
 * @param tenantId tenant filter, or null
 * @param userId user filter, or null
 * @param sessionId session filter, or null
 * @param status {@code started}, {@code succeeded}, {@code failed} or {@code timed_out}; or null
 * @param email email filter, or null
 * @param search free text, every word must match; or null
 * @param from earliest time, or null
 * @param to latest time, or null
 * @param limit page size 1-100, or null for 25
 * @param cursor the cursor, or null
 */
public record ListEventsParams(
    List<String> events,
    String tenantId,
    String userId,
    String sessionId,
    String status,
    String email,
    String search,
    Instant from,
    Instant to,
    Integer limit,
    String cursor) {

  /**
   * Copies the event list.
   *
   * @param events event names
   * @param tenantId tenant filter
   * @param userId user filter
   * @param sessionId session filter
   * @param status status filter
   * @param email email filter
   * @param search free text
   * @param from earliest time
   * @param to latest time
   * @param limit page size
   * @param cursor the cursor
   */
  public ListEventsParams {
    events = events == null ? List.of() : List.copyOf(events);
  }

  /**
   * A new builder.
   *
   * @return the builder
   */
  public static Builder builder() {
    return new Builder();
  }

  /**
   * The same filters at another cursor.
   *
   * @param cursor the cursor
   * @return new params
   */
  public ListEventsParams withCursor(String cursor) {
    return new ListEventsParams(
        events, tenantId, userId, sessionId, status, email, search, from, to, limit, cursor);
  }

  /** Builds {@link ListEventsParams}. */
  public static final class Builder {
    private List<String> events = List.of();
    private String tenantId;
    private String userId;
    private String sessionId;
    private String status;
    private String email;
    private String search;
    private Instant from;
    private Instant to;
    private Integer limit;
    private String cursor;

    private Builder() {}

    /**
     * Event names, e.g. {@code user.login}.
     *
     * @param events the names
     * @return this builder
     */
    public Builder events(String... events) {
      this.events = List.of(events);
      return this;
    }

    /**
     * Only events of a tenant.
     *
     * @param tenantId the tenant ID
     * @return this builder
     */
    public Builder tenantId(String tenantId) {
      this.tenantId = tenantId;
      return this;
    }

    /**
     * Only events of a user.
     *
     * @param userId the user ID
     * @return this builder
     */
    public Builder userId(String userId) {
      this.userId = userId;
      return this;
    }

    /**
     * Only events of a session.
     *
     * @param sessionId the session ID
     * @return this builder
     */
    public Builder sessionId(String sessionId) {
      this.sessionId = sessionId;
      return this;
    }

    /**
     * Only events with a status.
     *
     * @param status the status
     * @return this builder
     */
    public Builder status(String status) {
      this.status = status;
      return this;
    }

    /**
     * Only events of an email.
     *
     * @param email the email
     * @return this builder
     */
    public Builder email(String email) {
      this.email = email;
      return this;
    }

    /**
     * Free-text search.
     *
     * @param search the text
     * @return this builder
     */
    public Builder search(String search) {
      this.search = search;
      return this;
    }

    /**
     * Earliest time.
     *
     * @param from the time
     * @return this builder
     */
    public Builder from(Instant from) {
      this.from = from;
      return this;
    }

    /**
     * Latest time.
     *
     * @param to the time
     * @return this builder
     */
    public Builder to(Instant to) {
      this.to = to;
      return this;
    }

    /**
     * Page size, 1-100.
     *
     * @param limit the size
     * @return this builder
     */
    public Builder limit(int limit) {
      this.limit = limit;
      return this;
    }

    /**
     * Start at a cursor.
     *
     * @param cursor the cursor
     * @return this builder
     */
    public Builder cursor(String cursor) {
      this.cursor = cursor;
      return this;
    }

    /**
     * Builds the params.
     *
     * @return the params
     */
    public ListEventsParams build() {
      return new ListEventsParams(
          events, tenantId, userId, sessionId, status, email, search, from, to, limit, cursor);
    }
  }
}
