package dev.barrikeit.core.web;

import dev.barrikeit.core.logger.LoggerConfig;
import dev.barrikeit.core.web.filter.CorrelationIdFilter;
import jakarta.servlet.ServletContext;
import jakarta.servlet.ServletContextEvent;
import jakarta.servlet.ServletContextListener;
import jakarta.servlet.ServletException;
import org.slf4j.MDC;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.context.logging.LoggingApplicationListener;
import org.springframework.boot.web.servlet.support.SpringBootServletInitializer;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.web.context.WebApplicationContext;

/**
 * The main class of an application whose log is that of the {@code logger} module, and which runs both
 * by itself and inside a servlet container:
 *
 * <pre>
 * {@literal @}SpringBootApplication
 * public class Main extends LoggedApplication {
 *   public static void main(String[] args) {
 *     start(Main.class, args);
 *   }
 * }
 * </pre>
 *
 * <p>Both ways set the log up from {@code logger.yaml} before Spring writes anything, put the
 * correlation id of {@link CorrelationIdFilter} in the lines of each request, and close the file once
 * the application has finished.
 *
 * <p>The class must not have a logger in a static field, such as the one of {@code @Slf4j}: it would be
 * created before {@code main}, too early to choose how Java closes the log, and the last lines of an
 * application that runs by itself would be lost.
 */
public abstract class LoggedApplication extends SpringBootServletInitializer {

  /** Runs the application by itself, with its own server. */
  protected static ConfigurableApplicationContext start(Class<?> application, String... args) {
    LoggerConfig.setRequestId(LoggedApplication::correlationId);
    LoggerConfig.configureUntilClosed();
    // Spring Boot runs it after closing the application, when the JVM stops
    SpringApplication.getShutdownHandlers().add(LoggerConfig::close);
    try {
      return SpringApplication.run(application, args);
    } catch (Throwable e) {
      LoggerConfig.letJavaClose(); // Spring Boot may not have got to that point
      throw e;
    }
  }

  /** Called by the servlet container. */
  @Override
  public void onStartup(ServletContext servletContext) throws ServletException {
    LoggerConfig.setRequestId(LoggedApplication::correlationId);
    LoggerConfig.configureInContainer();
    // Added before the one of Spring, so called after it: the last lines are still written
    servletContext.addListener(
        new ServletContextListener() {
          @Override
          public void contextDestroyed(ServletContextEvent event) {
            LoggerConfig.close();
          }
        });
    try {
      super.onStartup(servletContext);
    } catch (Throwable e) {
      LoggerConfig.close(); // the container does not call the listener
      throw e;
    }
  }

  /**
   * Without the part of Spring Boot that sets the log up. The usual way to turn it off is a property of
   * the JVM, which would change the other applications of the server too.
   */
  @Override
  protected WebApplicationContext run(SpringApplication application) {
    application.setListeners(
        application.getListeners().stream()
            .filter(listener -> !(listener instanceof LoggingApplicationListener))
            .toList());
    return super.run(application);
  }

  private static String correlationId() {
    return MDC.get(CorrelationIdFilter.MDC_KEY);
  }
}
