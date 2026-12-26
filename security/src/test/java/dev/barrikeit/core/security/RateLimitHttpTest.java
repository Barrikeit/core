package dev.barrikeit.core.security;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.annotation.DirtiesContext;

@SpringBootTest(
    classes = TestApp.class,
    webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
    properties = "security.rate-limit.capacity=2")
@DirtiesContext(classMode = DirtiesContext.ClassMode.BEFORE_EACH_TEST_METHOD)
class RateLimitHttpTest extends HttpTestBase {

  @Test
  void anEncodedAddressCountsAsTheSameAddress() throws Exception {
    for (int i = 0; i < 2; i++) {
      assertThat(login("/api/v1/auth/%6Cogin").statusCode()).isEqualTo(401);
    }
    assertThat(login("/api/v1/auth/%6Cogin").statusCode()).isEqualTo(429);
    assertThat(login("/api/v1/auth/login").statusCode()).isEqualTo(429);
  }

  @Test
  void aForgedForwardedHeaderDoesNotGiveANewAllowance() throws Exception {
    for (int i = 0; i < 2; i++) {
      assertThat(login("/api/v1/auth/login", "X-Forwarded-For", "10.0.0." + i).statusCode())
          .isEqualTo(401);
    }
    assertThat(login("/api/v1/auth/login", "X-Forwarded-For", "10.0.0.9").statusCode())
        .isEqualTo(429);
  }

  private java.net.http.HttpResponse<String> login(String path, String... headers)
      throws Exception {
    return send("POST", path, credentials("alice", "wrong"), headers);
  }
}
