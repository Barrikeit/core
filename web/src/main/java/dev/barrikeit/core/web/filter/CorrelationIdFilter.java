package dev.barrikeit.core.web.filter;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.ServletRequestEvent;
import jakarta.servlet.ServletRequestListener;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.servlet.http.HttpServletResponseWrapper;
import java.io.IOException;
import java.util.UUID;
import java.util.regex.Pattern;
import lombok.extern.slf4j.Slf4j;
import org.slf4j.MDC;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * Assigns a unique correlation ID to every HTTP request.
 *
 * <p>The ID is taken from the incoming {@code X-Correlation-ID} header if it is safe to write in the
 * log: letters, digits, {@code -} and {@code _}, 64 at most. Otherwise it is a new UUID. The answer
 * has the one in use in the same header.
 *
 * <p>The ID is placed in the SLF4J MDC under the key {@code correlationId}. With {@code
 * LoggedApplication}, it is in every log line that the thread of the request writes. For work that the
 * request leaves to another thread, see {@link #withCurrentId}.
 *
 * <p>Registered as the outermost filter ({@code Ordered.HIGHEST_PRECEDENCE}) so the correlation ID
 * is available in all downstream filters and controllers.
 */
@Slf4j
@Component
@Order(Ordered.HIGHEST_PRECEDENCE)
public class CorrelationIdFilter extends OncePerRequestFilter {

  public static final String HEADER = "X-Correlation-ID";
  public static final String MDC_KEY = "correlationId";

  private static final Pattern SAFE = Pattern.compile("[A-Za-z0-9_-]{1,64}");
  private static final String ID = CorrelationIdFilter.class.getName() + ".ID";
  private static final String LISTENED = CorrelationIdFilter.class.getName() + ".LISTENED";

  /** The task, with the ID of the current request in the log lines of whatever thread runs it. */
  public static Runnable withCurrentId(Runnable task) {
    String id = MDC.get(MDC_KEY);
    return id == null
        ? task
        : () -> {
          String previous = MDC.get(MDC_KEY);
          MDC.put(MDC_KEY, id);
          try {
            task.run();
          } finally {
            restore(previous);
          }
        };
  }

  private static void restore(String previous) {
    if (previous == null) {
      MDC.remove(MDC_KEY);
    } else {
      MDC.put(MDC_KEY, previous);
    }
  }

  /** The server can go on with a request in another thread, or to answer with its error page. */
  @Override
  protected boolean shouldNotFilterAsyncDispatch() {
    return false;
  }

  @Override
  protected boolean shouldNotFilterErrorDispatch() {
    return false;
  }

  @Override
  protected void doFilterInternal(
      HttpServletRequest request, HttpServletResponse response, FilterChain chain)
      throws ServletException, IOException {

    String known = (String) request.getAttribute(ID);
    String correlationId = known != null ? known : choose(request.getHeader(HEADER));
    request.setAttribute(ID, correlationId);
    MDC.put(MDC_KEY, correlationId);
    response.setHeader(HEADER, correlationId);
    if (known == null) {
      log.debug("Assigned correlationId={}", correlationId);
    }

    boolean failed = true;
    try {
      chain.doFilter(request, new KeepsHeader(response, correlationId));
      failed = false;
    } finally {
      // The server logs the exception after the filters: EndOfRequest removes the ID then
      if (!failed || request.getAttribute(LISTENED) == null) {
        MDC.remove(MDC_KEY);
      }
    }
  }

  /** In a separate Tomcat, Spring Boot empties the answer before writing an error. */
  private static class KeepsHeader extends HttpServletResponseWrapper {

    private final String correlationId;

    KeepsHeader(HttpServletResponse response, String correlationId) {
      super(response);
      this.correlationId = correlationId;
    }

    @Override
    public void reset() {
      super.reset();
      setHeader(HEADER, correlationId);
    }
  }

  private static String choose(String sent) {
    return sent != null && SAFE.matcher(sent).matches() ? sent : UUID.randomUUID().toString();
  }

  /** The server calls it before the filters, and after it has logged what the filters threw. */
  @Component
  public static class EndOfRequest implements ServletRequestListener {

    @Override
    public void requestInitialized(ServletRequestEvent event) {
      event.getServletRequest().setAttribute(LISTENED, true);
    }

    @Override
    public void requestDestroyed(ServletRequestEvent event) {
      MDC.remove(MDC_KEY);
    }
  }
}
