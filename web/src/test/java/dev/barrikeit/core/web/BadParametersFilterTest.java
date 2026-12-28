package dev.barrikeit.core.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import dev.barrikeit.core.web.filter.BadParametersFilter;
import jakarta.servlet.FilterChain;
import jakarta.servlet.http.HttpServletRequest;
import java.util.Map;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.mock.web.MockFilterChain;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.web.ErrorResponse;

class BadParametersFilterTest {

  /** A request that counts how many times its parameters are read, and can fail as in Tomcat 11. */
  private static class Request extends MockHttpServletRequest {
    private boolean wrong;
    private int reads;

    Request(String contentType) {
      super("POST", "/");
      setContentType(contentType);
      setParameter("a", "1", "2");
    }

    @Override
    public Map<String, String[]> getParameterMap() {
      reads++;
      if (wrong) throw new IllegalStateException("wrong");
      return super.getParameterMap();
    }
  }

  private static HttpServletRequest filtered(Request request) throws Exception {
    AtomicReference<HttpServletRequest> seen = new AtomicReference<>();
    FilterChain chain = (r, response) -> seen.set((HttpServletRequest) r);
    new BadParametersFilter().doFilter(request, new MockHttpServletResponse(), chain);
    return seen.get();
  }

  @Test
  void aValidRequestIsNotChanged() throws Exception {
    Request request = new Request("application/json");
    assertThat(filtered(request)).isSameAs(request);
    assertThat(filtered(new Request(null)).getParameterValues("a")).containsExactly("1", "2");
  }

  @ParameterizedTest
  @ValueSource(
      strings = {
        "application/x-www-form-urlencoded",
        "Application/X-WWW-Form-Urlencoded; charset=UTF-8",
        "multipart/form-data; boundary=x"
      })
  void theBodyOfAFormIsNotReadUntilSomebodyAsks(String contentType) throws Exception {
    Request request = new Request(contentType);
    HttpServletRequest seen = filtered(request);
    assertThat(request.reads).isZero();
    assertThat(seen.getParameter("a")).isEqualTo("1");
    assertThat(seen.getParameterValues("a")).containsExactly("1", "2");
    assertThat(seen.getParameter("b")).isNull();
    assertThat(request.reads).isPositive();
  }

  @Test
  void theFiltersSeeNoParametersIfTheyAreWrong() throws Exception {
    Request request = new Request("application/json");
    request.wrong = true;
    HttpServletRequest seen = filtered(request);
    assertThat(seen.getParameter("a")).isNull();
    assertThat(seen.getParameterValues("a")).isNull();
    assertThat(seen.getParameterMap()).isEmpty();
    assertThat(seen.getParameterNames().hasMoreElements()).isFalse();
  }

  @Test
  void aWrongFormIsAClientErrorForTheFirstToReadIt() throws Exception {
    Request request = new Request("application/x-www-form-urlencoded");
    request.wrong = true;
    HttpServletRequest seen = filtered(request);
    MockFilterChain chain = new MockFilterChain();
    new BadParametersFilter.Answer(null).doFilter(seen, new MockHttpServletResponse(), chain);
    assertThat(chain.getRequest()).isSameAs(seen);
    assertThatThrownBy(() -> seen.getParameter("a"))
        .isInstanceOfSatisfying(
            ErrorResponse.class, e -> assertThat(e.getStatusCode().value()).isEqualTo(400));
    assertThat(seen.getParameter("a")).isNull(); // so that the error can be written
  }
}
