package dev.barrikeit.core.security;

import static org.assertj.core.api.Assertions.assertThat;

import java.net.Socket;
import java.nio.charset.StandardCharsets;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;

/** On a real Tomcat, which is the one that refuses the parameters. */
@ExtendWith(OutputCaptureExtension.class)
@SpringBootTest(
    classes = TestApp.class,
    webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
    properties = "security.rate-limit.enabled=false")
class BadParametersTest extends HttpTestBase {

  private static final String OPEN = "/open/11111111-1111-1111-1111-111111111111";

  /** As it is, because Java's own client refuses to send a percent sign that is not encoded. */
  private String raw(String method, String path, String type, String body, String... headers)
      throws Exception {
    StringBuilder request =
        new StringBuilder(method + " " + path + " HTTP/1.1\r\nHost: localhost\r\n")
            .append("Connection: close\r\nContent-Type: " + type + "\r\n")
            .append("Content-Length: " + body.length() + "\r\n");
    for (String header : headers) request.append(header).append("\r\n");
    try (Socket socket = new Socket("localhost", port)) {
      socket.setSoTimeout(10_000);
      socket
          .getOutputStream()
          .write((request + "\r\n" + body).getBytes(StandardCharsets.UTF_8));
      return new String(socket.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
    }
  }

  private static void isRefused(String answer) {
    assertThat(answer)
        .startsWith("HTTP/1.1 400")
        .contains("X-Content-Type-Options: nosniff", "application/problem+json")
        .contains("\"type\":\"urn:error:bad-request\"", "\"title\":\"Bad Request\"")
        .contains("\"correlationId\":\"");
  }

  @ParameterizedTest
  @ValueSource(strings = {"?x=%FF", "?search=%", "?&&=&", "?x=%zz&y=1"})
  void aBadlyEncodedParameterIsABadRequest(String query, CapturedOutput output) throws Exception {
    isRefused(raw("GET", OPEN + query, "text/plain", ""));
    isRefused(raw("GET", "/open/nothing/else" + query, "text/plain", ""));
    assertThat(output.getAll()).doesNotContain("ERROR", "InvalidParameterException");
  }

  @Test
  void alsoInALogin(CapturedOutput output) throws Exception {
    String login = "/api/v1/auth/login";
    String body = credentials("alice", TestApp.PASSWORD);
    isRefused(raw("POST", login + "?x=%FF", "application/json", body));
    assertThat(raw("POST", login + "?x=%25", "application/json", body)).startsWith("HTTP/1.1 200");
    assertThat(output.getAll()).doesNotContain("ERROR", "InvalidParameterException");
  }

  /** Who cannot enter is told so first, as with any other mistake in the request. */
  @Test
  void aProtectedAddressStillAsksForTheLoginFirst(CapturedOutput output) throws Exception {
    assertThat(raw("GET", "/private?x=%FF", "text/plain", ""))
        .startsWith("HTTP/1.1 401")
        .contains("\"type\":\"urn:error:unauthorized\"");
    assertThat(output.getAll()).doesNotContain("ERROR", "InvalidParameterException");
  }

  @Test
  void aFormWithWrongParametersIsNotAServerError(CapturedOutput output) throws Exception {
    String form = "application/x-www-form-urlencoded";
    assertThat(raw("POST", "/api/v1/auth/login?x=%FF", form, "a=%FF")).startsWith("HTTP/1.1 4");
    assertThat(raw("POST", OPEN + "?x=%FF", form, "a=1")).startsWith("HTTP/1.1 4");
    assertThat(output.getAll()).doesNotContain("ERROR", "InvalidParameterException");
  }

  @Test
  void theAnswerCanBeReadFromAnotherOrigin() throws Exception {
    assertThat(raw("GET", OPEN + "?search=%", "text/plain", "", "Origin: http://localhost"))
        .startsWith("HTTP/1.1 400")
        .contains("Vary: Origin");
  }
}
