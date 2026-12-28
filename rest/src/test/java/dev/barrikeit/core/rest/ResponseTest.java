package dev.barrikeit.core.rest;

import static org.assertj.core.api.Assertions.assertThat;

import dev.barrikeit.core.web.JsonHttpMessageConverter;
import dev.barrikeit.core.web.filter.CorrelationIdFilter;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.slf4j.MDC;

class ResponseTest {

  @AfterEach
  void clean() {
    MDC.clear();
  }

  /** The order of 2.3.0, which comes from its private constructor. */
  @Test
  void itsPropertiesKeepTheirOrder() {
    MDC.put(CorrelationIdFilter.MDC_KEY, "x");
    String json =
        new JsonHttpMessageConverter()
            .getMapper()
            .writeValueAsString(Response.ok(List.of(1), Map.of("page", 0)));
    assertThat(json)
        .matches(
            "\\{\"status\":\"OK\",\"content\":\\[1],\"meta\":\\{\"page\":0},"
                + "\"timestamp\":\\d+\\.\\d{9},\"requestId\":\"x\"}");
  }

  @Test
  void theMessageGoesBeforeTheContent() {
    assertThat(new JsonHttpMessageConverter().getMapper().writeValueAsString(Response.error("Boom")))
        .matches("\\{\"status\":\"[^\"]+\",\"message\":\"Boom\",\"timestamp\":[\\d.]+}");
  }
}
