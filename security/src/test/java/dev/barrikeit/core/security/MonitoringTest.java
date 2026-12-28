package dev.barrikeit.core.security;

import static org.assertj.core.api.Assertions.assertThat;

import dev.barrikeit.core.monitoring.LoggingAspect;
import dev.barrikeit.core.monitoring.ServerStatusTask;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.ApplicationContext;
import org.springframework.scheduling.config.ScheduledTaskHolder;

/** An application that scans the whole of core, but asks for neither of these. */
@SpringBootTest(
    classes = TestApp.class,
    properties = "spring.datasource.url=jdbc:h2:mem:monitoring;DB_CLOSE_DELAY=-1")
class MonitoringTest {

  @Autowired ApplicationContext context;

  @Test
  void theLoggingAspectAndTheServerStatusAreOffByDefault() {
    assertThat(context.getBeansOfType(LoggingAspect.class)).isEmpty();
    assertThat(context.getBeansOfType(ServerStatusTask.class)).isEmpty();
    assertThat(context.getBeansOfType(ScheduledTaskHolder.class)).isEmpty();
  }
}
