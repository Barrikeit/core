package example.logging;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import dev.barrikeit.core.monitoring.LoggingAspect;
import example.other.OtherService;
import java.util.List;
import org.aspectj.lang.annotation.Aspect;
import org.aspectj.lang.annotation.Pointcut;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import org.springframework.context.annotation.EnableAspectJAutoProxy;
import org.springframework.stereotype.Component;
import org.springframework.stereotype.Repository;
import org.springframework.stereotype.Service;
import org.springframework.web.bind.annotation.RestController;

/** An application that chooses its own package, {@code example.logging}. */
class LoggingAspectTest {

  private final Logger root = (Logger) LoggerFactory.getLogger("example");
  private final ListAppender<ILoggingEvent> lines = new ListAppender<>();
  private AnnotationConfigApplicationContext context;

  @BeforeEach
  void start() {
    root.setLevel(Level.DEBUG);
    lines.start();
    root.addAppender(lines);
    context =
        new AnnotationConfigApplicationContext(
            Config.class,
            ApplicationAspect.class,
            Rows.class,
            Greetings.class,
            Endpoint.class,
            Helper.class,
            OtherService.class);
  }

  @AfterEach
  void stop() {
    context.close();
    root.detachAppender(lines);
    root.setLevel(null);
  }

  @Test
  void repositoriesServicesAndControllersAreLoggedWithTheirOwnName() {
    assertThat(context.getBean(Rows.class).greet("secret")).isEqualTo("rows secret");
    assertThat(context.getBean(Greetings.class).greet("secret")).isEqualTo("service secret");
    assertThat(context.getBean(Endpoint.class).greet("secret")).isEqualTo("endpoint secret");

    assertThat(lines())
        .containsExactly(
            "DEBUG example.logging.Rows Enter: greet()",
            "DEBUG example.logging.Rows Exit: greet()",
            "DEBUG example.logging.Greetings Enter: greet()",
            "DEBUG example.logging.Greetings Exit: greet()",
            "DEBUG example.logging.Endpoint Enter: greet()",
            "DEBUG example.logging.Endpoint Exit: greet()");
  }

  @Test
  void otherComponentsAndPackagesAreNot() {
    assertThat(context.getBean(Helper.class).greet()).isEqualTo("helper");
    assertThat(context.getBean(OtherService.class).greet()).isEqualTo("hello");

    assertThat(lines()).isEmpty();
  }

  @Test
  void exceptionsAreOnlyNamedAndReachTheCaller() {
    Greetings greetings = context.getBean(Greetings.class);

    assertThatThrownBy(() -> greetings.fail("secret"))
        .isExactlyInstanceOf(IllegalArgumentException.class)
        .hasMessage("secret");
    assertThat(lines())
        .containsExactly(
            "DEBUG example.logging.Greetings Enter: fail()",
            "DEBUG example.logging.Greetings Exit: fail() with exception = IllegalArgumentException");
  }

  @Test
  void nothingIsLoggedAboveDebug() {
    root.setLevel(Level.INFO);

    context.getBean(Greetings.class).greet("secret");

    assertThat(lines()).isEmpty();
  }

  private List<String> lines() {
    return lines.list.stream()
        .map(e -> e.getLevel() + " " + e.getLoggerName() + " " + e.getFormattedMessage())
        .toList();
  }

  @EnableAspectJAutoProxy(proxyTargetClass = true) // what Spring Boot does by itself
  static class Config {}

  @Aspect
  static class ApplicationAspect extends LoggingAspect {
    @Override
    @Pointcut("within(example.logging..*)")
    public void applicationPackages() {}
  }
}

@Repository
class Rows {
  public String greet(String name) {
    return "rows " + name;
  }
}

@Service
class Greetings {
  public String greet(String name) {
    return "service " + name;
  }

  public void fail(String name) {
    throw new IllegalArgumentException(name);
  }
}

@RestController
class Endpoint {
  public String greet(String name) {
    return "endpoint " + name;
  }
}

@Component
class Helper {
  public String greet() {
    return "helper";
  }
}
