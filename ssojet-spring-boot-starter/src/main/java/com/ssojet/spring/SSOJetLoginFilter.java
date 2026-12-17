package com.ssojet.spring;

import com.ssojet.SSOJetException;
import com.ssojet.oidc.CallbackParams;
import com.ssojet.oidc.CallbackResult;
import com.ssojet.oidc.LoginOptions;
import com.ssojet.oidc.LoginRequest;
import com.ssojet.oidc.LoginTransaction;
import com.ssojet.oidc.ReturnTo;
import com.ssojet.oidc.SSOJetClient;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.servlet.http.HttpSession;
import java.io.IOException;
import java.io.Serializable;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.apache.commons.logging.Log;
import org.apache.commons.logging.LogFactory;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.core.context.SecurityContextHolderStrategy;
import org.springframework.security.web.context.SecurityContextRepository;
import org.springframework.web.filter.OncePerRequestFilter;
import org.springframework.web.util.UrlPathHelper;

/**
 * Handles the login (GET) and callback (GET) endpoints. Login transactions are kept in the HTTP
 * session, keyed by state and used once; at a successful callback the session is replaced by a new
 * one (no session fixation) and the security context is saved into it.
 */
public final class SSOJetLoginFilter extends OncePerRequestFilter {
  /** Session attribute holding pending login transactions. */
  static final String TRANSACTIONS_ATTRIBUTE = SSOJetLoginFilter.class.getName() + ".TRANSACTIONS";

  /**
   * Query parameters of the login endpoint that are forwarded to the authorization request. Nothing
   * else is forwarded.
   */
  static final List<String> FORWARDED_PARAMS =
      List.of("connection_id", "connection", "organization", "login_hint", "prompt");

  /** Pending logins per session; the oldest is dropped beyond this (several tabs). */
  static final int MAX_PENDING_LOGINS = 5;

  private static final Log LOG = LogFactory.getLog(SSOJetLoginFilter.class);

  private final SSOJetClient client;
  private final String loginPath;
  private final String callbackPath;
  private final SSOJetAuthoritiesMapper authoritiesMapper;
  private final SecurityContextRepository contextRepository;
  private final UrlPathHelper paths = new UrlPathHelper();
  private SecurityContextHolderStrategy holder = SecurityContextHolder.getContextHolderStrategy();

  SSOJetLoginFilter(
      SSOJetClient client,
      String loginPath,
      String callbackPath,
      SSOJetAuthoritiesMapper authoritiesMapper,
      SecurityContextRepository contextRepository) {
    this.client = client;
    this.loginPath = loginPath;
    this.callbackPath = callbackPath;
    this.authoritiesMapper = authoritiesMapper;
    this.contextRepository = contextRepository;
  }

  void setSecurityContextHolderStrategy(SecurityContextHolderStrategy holder) {
    this.holder = holder;
  }

  @Override
  protected void doFilterInternal(
      HttpServletRequest request, HttpServletResponse response, FilterChain chain)
      throws ServletException, IOException {
    String path = paths.getPathWithinApplication(request);
    boolean get = "GET".equals(request.getMethod());
    if (get && loginPath.equals(path)) {
      login(request, response);
    } else if (get && callbackPath.equals(path)) {
      callback(request, response);
    } else {
      chain.doFilter(request, response);
    }
  }

  private void login(HttpServletRequest request, HttpServletResponse response) throws IOException {
    LoginOptions.Builder options =
        LoginOptions.builder().returnTo(request.getParameter("returnTo"));
    for (String name : FORWARDED_PARAMS) {
      String value = request.getParameter(name);
      if (value != null && !value.isEmpty()) {
        options.param(name, value);
      }
    }
    LoginRequest login;
    try {
      login = client.startLogin(options.build());
    } catch (SSOJetException e) {
      LOG.warn("SSOJet login could not start: " + e.getMessage());
      fail(response, HttpServletResponse.SC_SERVICE_UNAVAILABLE, "Login is unavailable");
      return;
    }
    HttpSession session = request.getSession(true);
    synchronized (mutex(session)) {
      Pending pending = pending(session);
      pending.put(login.transaction());
      session.setAttribute(TRANSACTIONS_ATTRIBUTE, pending);
    }
    noStore(response);
    response.sendRedirect(login.authorizationUrl().toString());
  }

  private void callback(HttpServletRequest request, HttpServletResponse response)
      throws IOException {
    CallbackParams params = CallbackParams.fromParameterMap(request.getParameterMap());
    LoginTransaction tx = null;
    HttpSession old = request.getSession(false);
    if (old != null && params.state() != null) {
      synchronized (mutex(old)) {
        Pending pending = pending(old);
        tx = pending.take(params.state());
        old.setAttribute(TRANSACTIONS_ATTRIBUTE, pending);
      }
    }
    CallbackResult result;
    try {
      result = client.handleCallback(params, tx);
    } catch (SSOJetException e) {
      // The message may echo attacker-controlled query values: log it, never render it.
      LOG.info("SSOJet login failed: " + e.code() + ": " + e.getMessage());
      fail(response, HttpServletResponse.SC_BAD_REQUEST, "Login failed. Please try again.");
      return;
    }

    // A brand-new session: no fixation, and nothing from the anonymous session carries over.
    if (old != null) {
      old.invalidate();
    }
    request.getSession(true);
    SSOJetUser user = new SSOJetUser(result.claims());
    SSOJetAuthenticationToken auth =
        new SSOJetAuthenticationToken(
            user, result.tokens(), authoritiesMapper.authorities(result.claims()));
    SecurityContext context = holder.createEmptyContext();
    context.setAuthentication(auth);
    holder.setContext(context);
    contextRepository.saveContext(context, request, response);
    noStore(response);
    response.sendRedirect(request.getContextPath() + ReturnTo.sanitize(result.returnTo()));
  }

  private static Object mutex(HttpSession session) {
    Object m = session.getAttribute(org.springframework.web.util.WebUtils.SESSION_MUTEX_ATTRIBUTE);
    return m != null ? m : session;
  }

  private static Pending pending(HttpSession session) {
    Object value = session.getAttribute(TRANSACTIONS_ATTRIBUTE);
    return value instanceof Pending p ? p : new Pending();
  }

  private static void noStore(HttpServletResponse response) {
    response.setHeader("Cache-Control", "no-store");
    response.setHeader("Pragma", "no-cache");
  }

  private static void fail(HttpServletResponse response, int status, String message)
      throws IOException {
    noStore(response);
    response.setStatus(status);
    response.setContentType("text/plain;charset=UTF-8");
    response.getOutputStream().write(message.getBytes(StandardCharsets.UTF_8));
  }

  /** Pending login transactions of one session, oldest first. */
  static final class Pending implements Serializable {
    private static final long serialVersionUID = 1L;

    private final LinkedHashMap<String, LoginTransaction> byState = new LinkedHashMap<>();

    void put(LoginTransaction tx) {
      byState.put(tx.state(), tx);
      while (byState.size() > MAX_PENDING_LOGINS) {
        String oldest = byState.keySet().iterator().next();
        byState.remove(oldest);
      }
    }

    /** Removes and returns the transaction whose state matches, compared in constant time. */
    LoginTransaction take(String state) {
      String match = null;
      for (Map.Entry<String, LoginTransaction> e : byState.entrySet()) {
        if (java.security.MessageDigest.isEqual(
            e.getKey().getBytes(StandardCharsets.UTF_8), state.getBytes(StandardCharsets.UTF_8))) {
          match = e.getKey();
        }
      }
      return match == null ? null : byState.remove(match);
    }

    int size() {
      return byState.size();
    }
  }
}
