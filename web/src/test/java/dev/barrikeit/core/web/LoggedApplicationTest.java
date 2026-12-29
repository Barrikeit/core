package dev.barrikeit.core.web;

import static org.assertj.core.api.Assertions.assertThat;

import dev.barrikeit.core.web.filter.CorrelationIdFilter;
import jakarta.annotation.PreDestroy;
import jakarta.servlet.http.HttpServlet;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.File;
import java.net.HttpURLConnection;
import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;
import java.util.logging.Handler;
import java.util.logging.LogRecord;
import java.util.logging.Logger;
import org.apache.catalina.Context;
import org.apache.catalina.LifecycleException;
import org.apache.catalina.startup.Tomcat;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.slf4j.MDC;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.EnableAutoConfiguration;
import org.springframework.boot.context.logging.LoggingApplicationListener;
import org.springframework.boot.web.servlet.FilterRegistrationBean;
import org.springframework.boot.web.servlet.ServletRegistrationBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;
import org.springframework.web.context.WebApplicationContext;

class LoggedApplicationTest {

  @TempDir Path folder;

  @Test
  void byItselfItWritesUntilItHasClosed() throws Exception {
    assertThat(run(Alone.class))
        .containsPattern("--- \\[main] \\[from-the-mdc] alone +- started")
        .contains("closing");
  }

  /** Tomcat, which stops first, closes the log if it can: the reason was lost. */
  @Test
  void whenItCannotStartTheReasonIsStillWritten() throws Exception {
    assertThat(run(Broken.class))
        .contains("Starting Servlet engine", "Stopping service", "it did not start");
  }

  /** With Tomcat's log manager, which gives each application a root logger of its own. */
  @Test
  void inASeparateTomcatItWritesItsOwnFileAndReleasesIt() throws Exception {
    assertThat(run(SeparateTomcat.class, separateTomcat("works")))
        .containsPattern("--- \\[[^]]+] \\[client-1] app +- in a request")
        .contains("closing");
    assertThat(Files.readString(folder.resolve("server.log")))
        .contains("org.apache.catalina")
        .doesNotContain("in a request", "closing");
  }

  /** Tomcat does not say that the application has ended, because it never started. */
  @Test
  void inASeparateTomcatAFailedStartReleasesTheFile() throws Exception {
    assertThat(run(SeparateTomcat.class, separateTomcat("fails"))).contains("starting");
  }

  private String[] separateTomcat(String application) throws Exception {
    String here = folder.toString().replace('\\', '/');
    Files.writeString(
        folder.resolve("tomcat.properties"),
        """
        handlers = java.util.logging.FileHandler
        .handlers = java.util.logging.FileHandler
        java.util.logging.FileHandler.pattern = %s/server.log
        java.util.logging.FileHandler.formatter = java.util.logging.SimpleFormatter
        """
            .formatted(here));
    return new String[] {
      "-Djava.util.logging.manager=org.apache.juli.ClassLoaderLogManager",
      "-Djava.util.logging.config.file=" + here + "/tomcat.properties",
      "-Dapplication=" + application
    };
  }

  /** In a process of its own, because it is about how the JVM stops, or its log manager. */
  private String run(Class<?> main, String... options) throws Exception {
    Files.writeString(
        folder.resolve("logger.yaml"),
        "logging:\n  file:\n    enabled: true\n    path: logs\n    name: alone\n");
    Path output = folder.resolve("output.txt");
    List<String> command = new ArrayList<>();
    command.add(System.getProperty("java.home") + "/bin/java");
    command.addAll(List.of(options));
    command.add(main.getName());
    ProcessBuilder builder = new ProcessBuilder(command);
    builder
        .environment()
        .put("CLASSPATH", folder + File.pathSeparator + System.getProperty("java.class.path"));
    Process process =
        builder
            .directory(folder.toFile())
            .redirectErrorStream(true)
            .redirectOutput(output.toFile())
            .start();
    assertThat(process.waitFor(60, TimeUnit.SECONDS)).isTrue();
    assertThat(process.exitValue()).as(Files.readString(output)).isZero();

    assertThat(folder.resolve("logs/alone-0.log.lck")).doesNotExist();
    return Files.readString(folder.resolve("logs/alone-0.log"));
  }

  @Configuration(proxyBeanMethods = false)
  static class Alone extends LoggedApplication {
    public static void main(String[] args) {
      start(Alone.class, "--spring.main.web-application-type=none");
      MDC.put("correlationId", "from-the-mdc");
      Logger.getLogger("alone").info("started");
      System.exit(0);
    }

    @PreDestroy
    void close() throws InterruptedException {
      Thread.sleep(500); // longer than Java takes to close the log
      Logger.getLogger("alone").info("closing");
    }
  }

  @Configuration(proxyBeanMethods = false)
  @EnableAutoConfiguration
  static class Broken extends LoggedApplication {
    public static void main(String[] args) {
      try {
        start(Broken.class, "--server.port=0");
        System.exit(1);
      } catch (RuntimeException e) {
        Logger.getLogger("alone").info("it did not start");
        System.exit(0);
      }
    }

    @Bean
    FilterRegistrationBean<CorrelationIdFilter> broken() {
      throw new IllegalStateException("broken");
    }
  }

  static class SeparateTomcat {
    public static void main(String[] args) throws Exception {
      boolean fails = System.getProperty("application").equals("fails");
      Tomcat tomcat = new Tomcat();
      tomcat.setBaseDir("tomcat");
      tomcat.setPort(0);
      Context context = tomcat.addContext("", new File("").getAbsolutePath());
      context.addServletContainerInitializer(
          (classes, servletContext) ->
              (fails ? new Failing() : new Separate()).onStartup(servletContext),
          null);
      try {
        tomcat.start();
      } catch (LifecycleException e) {
        check(fails, "it did not start");
      }
      check(context.getState().isAvailable() != fails, "state " + context.getState());
      if (!fails) {
        HttpURLConnection request =
            (HttpURLConnection)
                URI.create("http://localhost:" + tomcat.getConnector().getLocalPort() + "/hello")
                    .toURL()
                    .openConnection();
        request.setRequestProperty("X-Correlation-ID", "client-1");
        check(request.getResponseCode() == 200, "answer " + request.getResponseCode());
        context.stop();
      }
      // The server goes on. With the file still open, it could not be deleted on Windows
      check(!new File("logs/alone-0.log.lck").exists(), "the file is still open");
      System.exit(0);
    }

    private static void check(boolean right, String what) {
      if (!right) {
        System.err.println("Wrong: " + what);
        System.exit(3);
      }
    }
  }

  @Configuration(proxyBeanMethods = false)
  @Import({CorrelationIdFilter.class, CorrelationIdFilter.EndOfRequest.class})
  static class Separate extends LoggedApplication {

    @Bean
    ServletRegistrationBean<HttpServlet> hello() {
      return new ServletRegistrationBean<>(
          new HttpServlet() {
            @Override
            protected void doGet(HttpServletRequest request, HttpServletResponse response) {
              Logger.getLogger("app").info("in a request");
            }
          },
          "/hello");
    }

    @PreDestroy
    void close() {
      Logger.getLogger("app").info("closing");
    }
  }

  @Configuration(proxyBeanMethods = false)
  static class Failing extends LoggedApplication {

    @Bean
    FilterRegistrationBean<CorrelationIdFilter> broken() {
      Logger.getLogger("app").info("starting");
      throw new IllegalStateException("broken");
    }
  }

  /** This Tomcat has a single root logger, so it is not the application's to change. */
  @Test
  void inAContainerItLeavesTheServerAsItWas() throws Exception {
    Logger root = Logger.getLogger("");
    Map<String, String> failures = new ConcurrentHashMap<>();
    Handler server =
        new Handler() {
          @Override
          public void publish(LogRecord line) {
            if (line.getThrown() != null) {
              failures.put(line.getThrown().getMessage(), "" + MDC.get("correlationId"));
            }
          }

          @Override
          public void flush() {}

          @Override
          public void close() {}
        };
    root.addHandler(server);
    List<Handler> before = List.of(root.getHandlers());
    Thread.UncaughtExceptionHandler uncaught = Thread.getDefaultUncaughtExceptionHandler();
    String property = System.getProperty("org.springframework.boot.logging.LoggingSystem");

    Tomcat tomcat = new Tomcat();
    tomcat.setBaseDir(folder.toString());
    tomcat.setPort(0);
    Context context = tomcat.addContext("", folder.toString());
    InContainer application = new InContainer();
    context.addServletContainerInitializer(
        (classes, servletContext) -> application.onStartup(servletContext), null);
    try {
      tomcat.start();
      assertThat(application.listeners).isNotEmpty();
      assertThat(application.listeners).noneMatch(LoggingApplicationListener.class::isInstance);
      assertThat(root.getHandlers()).containsExactlyElementsOf(before);
      assertThat(Thread.getDefaultUncaughtExceptionHandler()).isSameAs(uncaught);
      assertThat(System.getProperty("org.springframework.boot.logging.LoggingSystem"))
          .isEqualTo(property);

      HttpURLConnection request =
          (HttpURLConnection)
              URI.create("http://localhost:" + tomcat.getConnector().getLocalPort() + "/boom")
                  .toURL()
                  .openConnection();
      assertThat(request.getResponseCode()).isEqualTo(500);
      // Logged by Tomcat, after all the filters
      assertThat(failures).containsEntry("boom", request.getHeaderField("X-Correlation-ID"));
    } finally {
      tomcat.stop();
      tomcat.destroy();
      root.removeHandler(server);
    }
  }

  @Configuration(proxyBeanMethods = false)
  @Import({CorrelationIdFilter.class, CorrelationIdFilter.EndOfRequest.class})
  static class InContainer extends LoggedApplication {

    private List<?> listeners;

    InContainer() {
      setRegisterErrorPageFilter(false); // it would log the exception itself
    }

    @Override
    protected WebApplicationContext run(SpringApplication application) {
      WebApplicationContext context = super.run(application);
      listeners = List.copyOf(application.getListeners());
      return context;
    }

    @Bean
    ServletRegistrationBean<HttpServlet> boom() {
      return new ServletRegistrationBean<>(
          new HttpServlet() {
            @Override
            protected void doGet(HttpServletRequest request, HttpServletResponse response) {
              throw new IllegalStateException("boom");
            }
          },
          "/boom");
    }
  }
}
