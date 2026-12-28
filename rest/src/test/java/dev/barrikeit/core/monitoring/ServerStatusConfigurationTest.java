package dev.barrikeit.core.monitoring;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.sql.Connection;
import java.sql.SQLException;
import java.time.Duration;
import java.util.Map;
import java.util.stream.Collectors;
import javax.sql.DataSource;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import org.springframework.context.annotation.ClassPathBeanDefinitionScanner;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;
import org.springframework.scheduling.concurrent.ThreadPoolTaskScheduler;
import org.springframework.scheduling.config.FixedDelayTask;
import org.springframework.scheduling.config.ScheduledTaskHolder;

@ExtendWith(OutputCaptureExtension.class)
class ServerStatusConfigurationTest {

  private final DataSource dataSource = mock(DataSource.class);

  @Test
  void anApplicationThatImportsItGetsTheTasksAndTheirThread() {
    new ApplicationContextRunner()
        .withBean(DataSource.class, () -> dataSource)
        .withUserConfiguration(App.class)
        .run(
            context -> {
              ThreadPoolTaskScheduler scheduler =
                  context.getBean("taskScheduler", ThreadPoolTaskScheduler.class);
              assertThat(scheduler.getScheduledThreadPoolExecutor().getCorePoolSize()).isEqualTo(1);
              assertThat(scheduler.submit(() -> Thread.currentThread().getName()).get())
                  .isEqualTo("Server Status-1");

              Map<Duration, Duration> delays =
                  context.getBean(ScheduledTaskHolder.class).getScheduledTasks().stream()
                      .map(task -> (FixedDelayTask) task.getTask())
                      .collect(
                          Collectors.toMap(
                              FixedDelayTask::getInitialDelayDuration,
                              FixedDelayTask::getIntervalDuration));
              assertThat(delays)
                  .containsOnly(
                      Map.entry(Duration.ofMinutes(15), Duration.ofMinutes(15)),
                      Map.entry(Duration.ofMinutes(1), Duration.ofMinutes(60)));
            });
  }

  @Test
  void aComponentScanDoesNotSwitchItOn() {
    // The scan of an application in dev.barrikeit. The test's own App is left out by its name
    try (var context = new AnnotationConfigApplicationContext()) {
      var scanner = new ClassPathBeanDefinitionScanner(context);
      scanner.setIncludeAnnotationConfig(false);
      scanner.addExcludeFilter(
          (reader, factory) -> reader.getClassMetadata().getClassName().contains("Test"));
      assertThat(scanner.scan("dev.barrikeit.core.monitoring")).isZero();
    }
  }

  @Test
  void itWritesTheStateOfTheServer(CapturedOutput output) throws Exception {
    Connection connection = mock(Connection.class);
    when(connection.isValid(anyInt())).thenReturn(true);
    when(dataSource.getConnection()).thenReturn(connection).thenThrow(new SQLException("stopped"));
    ServerStatusTask task = new ServerStatusTask(dataSource);

    task.task();
    task.healthCheck();
    assertThat(output)
        .contains("Server Status - [UP]: [", "Database connection: true")
        .contains("Memory Usage - Used: ", "Disk Space - Free: ");

    task.healthCheck();
    assertThat(output).contains("Database connection check failed: stopped");
  }

  @Configuration
  @Import(ServerStatusConfiguration.class)
  static class App {}
}
