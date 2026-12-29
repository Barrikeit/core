package dev.barrikeit.core.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import dev.barrikeit.core.web.filter.CorrelationIdFilter;
import jakarta.servlet.DispatcherType;
import jakarta.servlet.FilterChain;
import jakarta.servlet.RequestDispatcher;
import jakarta.servlet.ServletException;
import jakarta.servlet.ServletRequestEvent;
import jakarta.servlet.http.HttpServletResponse;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.slf4j.MDC;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.mock.web.MockServletContext;

class CorrelationIdFilterTest {

  private static final String UUID = "[0-9a-f]{8}(-[0-9a-f]{4}){3}-[0-9a-f]{12}";

  private final CorrelationIdFilter filter = new CorrelationIdFilter();
  private final MockHttpServletRequest request = new MockHttpServletRequest("GET", "/x");
  private final MockHttpServletResponse response = new MockHttpServletResponse();
  private final List<String> seen = new ArrayList<>();
  private final FilterChain chain = (req, res) -> seen.add(id());

  @AfterEach
  void clear() {
    MDC.clear();
  }

  @ParameterizedTest
  @ValueSource(
      strings = {
        "a",
        "Order_42-b",
        "550e8400-e29b-41d4-a716-446655440000",
        "1234567890123456789012345678901234567890123456789012345678901234" // 64
      })
  void aSafeIdOfTheClientIsKept(String id) throws Exception {
    request.addHeader("X-Correlation-ID", id);
    filter.doFilter(request, response, chain);
    assertThat(seen).containsExactly(id);
    assertThat(response.getHeader("X-Correlation-ID")).isEqualTo(id);
    assertThat(id()).isNull();
  }

  @ParameterizedTest
  @ValueSource(
      strings = {
        "",
        " ",
        "a b",
        "a\n2026-01-01 00:00:00.000 INFO  --- [main] forged",
        "a\r",
        "a\n",
        "\u001B[31mred",
        "${jndi:ldap://example.com/a}",
        "] [",
        "\u00F1",
        "\u0661",
        "12345678901234567890123456789012345678901234567890123456789012345" // 65
      })
  void anyOtherIsReplaced(String id) throws Exception {
    request.addHeader("X-Correlation-ID", id);
    filter.doFilter(request, response, chain);
    assertThat(seen).singleElement().asString().matches(UUID);
    assertThat(response.getHeader("X-Correlation-ID")).isEqualTo(seen.getFirst());
  }

  @Test
  void theErrorPageHasTheIdOfItsRequest() throws Exception {
    filter.doFilter(request, response, chain);
    request.setDispatcherType(DispatcherType.ERROR);
    request.setAttribute(RequestDispatcher.ERROR_REQUEST_URI, "/x"); // Spring looks at this one
    filter.doFilter(request, response, chain);
    assertThat(seen).hasSize(2).containsOnly(response.getHeader("X-Correlation-ID"));
    assertThat(id()).isNull();
  }

  /** The rest of a request that waited for something, in another thread. */
  @Test
  void anAsyncDispatchHasTheIdOfItsRequest() throws Exception {
    filter.doFilter(request, response, chain);
    request.setDispatcherType(DispatcherType.ASYNC);
    filter.doFilter(request, response, chain);
    assertThat(seen).hasSize(2).containsOnly(response.getHeader("X-Correlation-ID"));
    assertThat(id()).isNull();
  }

  /** As Spring Boot's ErrorPageFilter does in a separate Tomcat. */
  @Test
  void emptyingTheAnswerKeepsTheHeader() throws Exception {
    filter.doFilter(
        request,
        response,
        (req, res) -> {
          seen.add(id());
          ((HttpServletResponse) res).setHeader("Other", "x");
          res.reset();
        });
    assertThat(response.getHeader("X-Correlation-ID")).isEqualTo(seen.getFirst());
    assertThat(response.getHeader("Other")).isNull();
  }

  /** The server logs the exception once the filters have ended. */
  @Test
  void afterAnExceptionTheIdLastsUntilTheRequestEnds() {
    FilterChain failing =
        (req, res) -> {
          throw new ServletException("x");
        };
    assertThatThrownBy(() -> filter.doFilter(request, response, failing)).hasMessage("x");
    assertThat(id()).as("nobody would remove it").isNull();

    CorrelationIdFilter.EndOfRequest listener = new CorrelationIdFilter.EndOfRequest();
    ServletRequestEvent event = new ServletRequestEvent(new MockServletContext(), request);
    listener.requestInitialized(event);
    assertThatThrownBy(() -> filter.doFilter(request, response, failing)).hasMessage("x");
    assertThat(id()).isEqualTo(response.getHeader("X-Correlation-ID"));
    listener.requestDestroyed(event);
    assertThat(id()).isNull();
  }

  @Test
  void workLeftToAnotherThreadKeepsTheId() throws Exception {
    MDC.put("correlationId", "first");
    Runnable task = CorrelationIdFilter.withCurrentId(() -> seen.add(id()));
    MDC.remove("correlationId");
    Runnable outside = CorrelationIdFilter.withCurrentId(() -> seen.add(id()));

    Thread thread =
        new Thread(
            () -> {
              task.run();
              outside.run(); // nothing is left behind
              MDC.put("correlationId", "second");
              task.run();
              outside.run();
            });
    thread.start();
    thread.join();
    assertThat(seen).containsExactly("first", null, "first", "second");
  }

  private static String id() {
    return MDC.get("correlationId");
  }
}
