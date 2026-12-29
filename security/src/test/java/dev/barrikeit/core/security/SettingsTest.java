package dev.barrikeit.core.security;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;

/** What an application needs in order to start. */
@ExtendWith(OutputCaptureExtension.class)
class SettingsTest {

  private static final String SECRET = "weak-secret-31-characters-long.";

  @Test
  void aShortSecretIsRefusedWithoutPrintingIt(CapturedOutput output) {
    assertThat(SECRET).hasSize(31);
    assertThatThrownBy(() -> start("--security.jwt.secret=" + SECRET));
    assertThat(output.getAll())
        .contains("security.jwt.secret is required and must have at least 32 characters")
        .doesNotContain(SECRET);
    start("--security.jwt.secret=" + SECRET + "x");
  }

  @ParameterizedTest
  @ValueSource(
      strings = {
        "security.jwt.secret=",
        "security.jwt.issuer=",
        "security.jwt.expiration=-1",
        "security.jwt.expiration-refresh=-1",
        "security.max-concurrent-sessions=0",
        "security.websocket.session-check-interval=0"
      })
  void otherInvalidSettingsAreRefused(String setting) {
    assertThatThrownBy(() -> start("--" + setting))
        .hasStackTraceContaining("BindValidationException");
  }

  /** They used to start, and then every login was a 401. */
  @ParameterizedTest
  @ValueSource(strings = {"capacity", "refill-tokens", "refill-period-minutes"})
  void theNumbersOfTheRateLimitAreAtLeastOne(String name) {
    String setting = "--security.rate-limit." + name + "=";
    for (String value : new String[] {"0", "-1"}) {
      assertThatThrownBy(() -> start(setting + value))
          .hasStackTraceContaining("security.rate-limit." + name + " must be at least 1");
    }
    start(setting + "1");
    start(setting + "0", "--security.rate-limit.enabled=false");
    start(setting + "0", "--security.enabled=false");
  }

  @ParameterizedTest
  @ValueSource(strings = {"expiration", "expiration-refresh"})
  void bothTokenLifetimesAreRequired(String name) {
    String other = name.equals("expiration") ? "expiration-refresh" : "expiration";
    String[] withoutIt = {
      "--spring.config.location=optional:classpath:/none/",
      "--security.jwt.issuer=test",
      "--security.jwt.secret=" + SECRET + "x",
      "--security.jwt." + other + "=60"
    };
    String message = "security.jwt." + name + " is required and must be at least 1 second";
    assertThatThrownBy(() -> start(withoutIt))
        .hasStackTraceContaining(message)
        .satisfies(
            error ->
                assertThat(org.assertj.core.util.Throwables.getStackTrace(error))
                    .doesNotContain("security.jwt." + other + " is required"));
    for (String value : new String[] {"0", "-1"}) {
      assertThatThrownBy(() -> start("--security.jwt." + name + "=" + value))
          .hasStackTraceContaining(message);
    }
    start("--security.enabled=false", "--security.jwt." + name + "=0");
  }

  /** Without the test's application.yaml, there are no JWT settings at all. */
  @Test
  void jwtSettingsAreOnlyRequiredWithSecurityEnabled(CapturedOutput output) {
    String noFile = "--spring.config.location=optional:classpath:/none/";
    assertThatThrownBy(() -> start(noFile));
    assertThat(output.getAll()).contains("security.jwt.secret is required");
    start(noFile, "--security.enabled=false");
    start("--security.enabled=false", "--security.jwt.secret=");
  }

  /** In a process of its own: a class loader cannot hide what the test's one has loaded. */
  @Test
  void aRestApplicationDoesNotNeedWebSocket() throws Exception {
    List<String> classpath =
        Arrays.stream(System.getProperty("java.class.path").split(File.pathSeparator))
            .filter(
                jar -> !jar.matches(".*(spring-websocket|-messaging|starter-websocket)-[^/\\\\]*jar"))
            .toList();
    File log = File.createTempFile("rest-only", ".log");
    log.deleteOnExit();
    ProcessBuilder builder =
        new ProcessBuilder(
            System.getProperty("java.home") + "/bin/java", RestOnly.class.getName());
    builder.environment().put("CLASSPATH", String.join(File.pathSeparator, classpath));
    Process process = builder.redirectErrorStream(true).redirectOutput(log).start();
    assertThat(process.waitFor(60, TimeUnit.SECONDS)).isTrue();
    assertThat(process.exitValue())
        .as(Files.readString(log.toPath(), StandardCharsets.UTF_8))
        .isZero();
  }

  static class RestOnly {
    public static void main(String[] args) {
      try {
        Class.forName("org.springframework.messaging.Message");
        System.exit(2);
      } catch (ClassNotFoundException expected) {
        start();
      }
    }
  }

  private static void start(String... arguments) {
    String[] all = Arrays.copyOf(arguments, arguments.length + 2);
    all[arguments.length] = "--server.port=0";
    all[arguments.length + 1] = "--spring.datasource.url=jdbc:h2:mem:settings";
    SpringApplication.run(TestApp.class, all).close();
  }
}
