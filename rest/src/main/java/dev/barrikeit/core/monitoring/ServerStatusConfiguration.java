package dev.barrikeit.core.monitoring;

import java.util.concurrent.ThreadFactory;
import java.util.concurrent.atomic.AtomicInteger;
import javax.sql.DataSource;
import org.springframework.context.annotation.Bean;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.concurrent.ThreadPoolTaskScheduler;

/**
 * Writes the server status in the log (see {@link ServerStatusTask}). An application that wants it
 * adds {@code @Import(ServerStatusConfiguration.class)} to one of its configurations.
 *
 * <p>Its {@code taskScheduler}, with a single thread, runs every {@code @Scheduled} method of the
 * application.
 *
 * <p>Not a {@code @Configuration}, because the component scan of an application in {@code
 * dev.barrikeit} would switch it on.
 */
@EnableScheduling
public class ServerStatusConfiguration {

  @Bean
  public ThreadPoolTaskScheduler taskScheduler() {
    ThreadPoolTaskScheduler scheduler = new ThreadPoolTaskScheduler();
    scheduler.setPoolSize(1);
    scheduler.setThreadFactory(new CustomThreadFactory("Server Status"));
    return scheduler;
  }

  @Bean
  public ServerStatusTask serverStatusTask(DataSource dataSource) {
    return new ServerStatusTask(dataSource);
  }

  private static class CustomThreadFactory implements ThreadFactory {
    private final String namePrefix;
    private final AtomicInteger counter = new AtomicInteger(0);

    public CustomThreadFactory(String namePrefix) {
      this.namePrefix = namePrefix;
    }

    @Override
    public Thread newThread(Runnable r) {
      return new Thread(r, namePrefix + "-" + counter.incrementAndGet());
    }
  }
}
