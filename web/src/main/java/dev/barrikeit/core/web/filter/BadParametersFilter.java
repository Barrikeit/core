package dev.barrikeit.core.web.filter;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletRequestWrapper;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.util.Collections;
import java.util.Enumeration;
import java.util.Locale;
import java.util.Map;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.ProblemDetail;
import org.springframework.stereotype.Component;
import org.springframework.web.ErrorResponse;
import org.springframework.web.filter.OncePerRequestFilter;
import org.springframework.web.servlet.HandlerExceptionResolver;

/**
 * Answers 400 to a request whose parameters cannot be read, such as {@code ?search=%} or
 * {@code ?x=%FF}. Since version 11, Tomcat throws an {@code IllegalStateException} to whoever reads the
 * first parameter, and it was a 500, or a 401 if it was a filter.
 *
 * <p>There are two filters. This one goes before all that read parameters, and hides them if they are
 * wrong. {@link Answer} goes after Spring Security, so that the 400 has the usual headers, and a request
 * that Spring Security refuses is refused as always.
 *
 * <p>The parameters of a form are in its body. They are not read here, but when somebody asks for them.
 */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE + 1)
public class BadParametersFilter extends OncePerRequestFilter {

  @Override
  protected void doFilterInternal(
      HttpServletRequest request, HttpServletResponse response, FilterChain chain)
      throws ServletException, IOException {
    SafeParameters safe = new SafeParameters(request);
    if (isForm(request)) {
      chain.doFilter(safe, response);
      return;
    }
    safe.getParameterMap();
    chain.doFilter(safe.wrong ? safe : request, response);
  }

  private static boolean isForm(HttpServletRequest request) {
    String type = request.getContentType();
    if (type == null) {
      return false;
    }
    String lower = type.trim().toLowerCase(Locale.ROOT);
    return lower.startsWith("application/x-www-form-urlencoded") || lower.startsWith("multipart/");
  }

  /** For {@code ExceptionController}, a client error like a parameter of the wrong type. */
  private static class BadParametersException extends RuntimeException implements ErrorResponse {

    @Override
    public HttpStatusCode getStatusCode() {
      return HttpStatus.BAD_REQUEST;
    }

    @Override
    public ProblemDetail getBody() {
      return ProblemDetail.forStatus(HttpStatus.BAD_REQUEST);
    }
  }

  /** Answers as the application answers any other request that it cannot read. */
  @Component
  @Order(0)
  public static class Answer extends OncePerRequestFilter {

    private final ObjectProvider<HandlerExceptionResolver> resolver;

    public Answer(
        @Qualifier("handlerExceptionResolver") ObjectProvider<HandlerExceptionResolver> resolver) {
      this.resolver = resolver;
    }

    @Override
    protected void doFilterInternal(
        HttpServletRequest request, HttpServletResponse response, FilterChain chain)
        throws ServletException, IOException {
      Object safe = request.getAttribute(SafeParameters.class.getName());
      if (!(safe instanceof SafeParameters parameters)) {
        chain.doFilter(request, response);
      } else if (!parameters.wrong) {
        parameters.refuse = true;
        chain.doFilter(request, response);
      } else if (resolver
              .getObject()
              .resolveException(request, response, null, new BadParametersException())
          == null) {
        response.sendError(HttpServletResponse.SC_BAD_REQUEST);
      }
    }
  }

  /** Without parameters if they cannot be read. In a form, the first to ask for them gets a 400. */
  private static class SafeParameters extends HttpServletRequestWrapper {

    private boolean wrong;
    private boolean refuse;

    SafeParameters(HttpServletRequest request) {
      super(request);
      request.setAttribute(SafeParameters.class.getName(), this);
    }

    @Override
    public Map<String, String[]> getParameterMap() {
      if (!wrong) {
        try {
          return super.getParameterMap();
        } catch (IllegalStateException e) {
          wrong = true;
          if (refuse) {
            throw new BadParametersException();
          }
        }
      }
      return Map.of();
    }

    @Override
    public String getParameter(String name) {
      String[] values = getParameterValues(name);
      return values == null || values.length == 0 ? null : values[0];
    }

    @Override
    public String[] getParameterValues(String name) {
      return getParameterMap().get(name);
    }

    @Override
    public Enumeration<String> getParameterNames() {
      return Collections.enumeration(getParameterMap().keySet());
    }
  }
}
