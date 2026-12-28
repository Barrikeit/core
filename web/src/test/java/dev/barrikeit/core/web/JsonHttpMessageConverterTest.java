package dev.barrikeit.core.web;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.Date;
import org.junit.jupiter.api.Test;
import org.springframework.http.ProblemDetail;
import tools.jackson.databind.json.JsonMapper;

/** What the clients received with Jackson 2. */
class JsonHttpMessageConverterTest {

  private final JsonMapper json = new JsonHttpMessageConverter().getMapper();

  enum Level {
    LOW;

    @Override
    public String toString() {
      return "the lowest";
    }
  }

  record Written(
      String url, Instant instant, OffsetDateTime offset, Date date, LocalDate day, Duration time, Level a) {}

  static class Read {
    public boolean active = true;
    public int size = 1;
  }

  @Test
  void datesAreNumbersAndThePropertiesKeepTheirOrder() {
    Instant instant = Instant.ofEpochSecond(1767225600, 5_000_000);
    assertThat(
            json.writeValueAsString(
                new Written(
                    "a/b",
                    instant,
                    OffsetDateTime.parse("2026-01-01T00:00:00Z"),
                    Date.from(instant),
                    LocalDate.of(2026, 1, 31),
                    Duration.ofMinutes(1),
                    Level.LOW)))
        .isEqualTo(
            "{\"url\":\"a/b\",\"instant\":1767225600.005000000,\"offset\":1767225600.000000000,"
                + "\"date\":1767225600005,\"day\":[2026,1,31],\"time\":60.000000000,\"a\":\"LOW\"}");
  }

  @Test
  void nullForAPrimitiveUnknownPropertiesAndExtraTextAreAccepted() {
    Read read =
        json.readValue("{\"active\": null, \"size\": null, \"other\": 1} and more", Read.class);
    assertThat(read.active).isFalse();
    assertThat(read.size).isZero();
  }

  @Test
  void aProblemHasItsPropertiesAtTheTopLevel() {
    ProblemDetail problem = ProblemDetail.forStatus(400);
    problem.setProperty("correlationId", "x");
    assertThat(json.writeValueAsString(problem))
        .isEqualTo("{\"title\":\"Bad Request\",\"status\":400,\"correlationId\":\"x\"}");
  }
}
