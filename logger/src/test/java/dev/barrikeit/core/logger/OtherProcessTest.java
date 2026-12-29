package dev.barrikeit.core.logger;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.File;
import java.lang.reflect.Method;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;
import java.util.function.Supplier;
import java.util.logging.Level;
import java.util.logging.LogManager;
import java.util.logging.Logger;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** What only a JVM of its own can show: how it stops, and the log of a separate Tomcat. */
class OtherProcessTest {

  @TempDir Path folder;

  // --- a program ---

  @Test
  void theLastLinesOfAProgramAreNotLost() throws Exception {
    writeConfig(folder, "program", "INFO");
    run(Program.class, "true", List.of());
    assertThat(Files.readString(folder.resolve("logs/program-0.log"))).contains("start", "the end");
    assertThat(folder.resolve("logs/program-0.log.lck")).doesNotExist();
  }

  /** As always: Java closes the log. */
  @Test
  void aProgramThatDoesNotCloseTheLogNeedsNothing() throws Exception {
    writeConfig(folder, "program", "INFO");
    run(Program.class, "false", List.of());
    assertThat(Files.readString(folder.resolve("logs/program-0.log"))).contains("start");
    assertThat(folder.resolve("logs/program-0.log.lck")).doesNotExist();
  }

  static class Program {
    public static void main(String[] args) {
      boolean closes = Boolean.parseBoolean(args[0]);
      if (closes) {
        LoggerConfig.configureUntilClosed();
      } else {
        LoggerConfig.configure();
      }
      Logger.getLogger("program").info("start");
      if (closes) {
        LogManager.getLogManager().reset(); // as an embedded Tomcat does when it stops
        Runtime.getRuntime().addShutdownHook(new Thread(Program::stop));
      }
    }

    private static void stop() {
      try {
        Thread.sleep(500); // longer than Java takes to close the log
      } catch (InterruptedException e) {
        throw new IllegalStateException(e);
      }
      Logger.getLogger("program").info("the end");
      LoggerConfig.close();
    }
  }

  // --- a separate Tomcat ---

  @Test
  void eachApplicationOfATomcatHasItsOwnLogAndTheServerKeepsItsOwn() throws Exception {
    writeConfig(folder.resolve("one"), "one", "ERROR");
    writeConfig(folder.resolve("two"), "two", "DEBUG");
    Path config = folder.resolve("tomcat.properties");
    Files.writeString(
        config,
        """
        handlers = java.util.logging.FileHandler
        .handlers = java.util.logging.FileHandler
        java.util.logging.FileHandler.pattern = %s/server.log
        java.util.logging.FileHandler.formatter = java.util.logging.SimpleFormatter
        """
            .formatted(path(folder)));
    String output =
        run(
            Tomcat.class,
            path(folder),
            List.of(
                "-Djava.util.logging.manager=org.apache.juli.ClassLoaderLogManager",
                "-Djava.util.logging.config.file=" + path(config)));

    String one = Files.readString(folder.resolve("one/logs/one-0.log.kept"));
    String two = Files.readString(folder.resolve("two/logs/two-0.log"));
    String server = Files.readString(folder.resolve("server.log"));
    assertThat(one)
        .contains("[id-one]", "hello from one", "last line of one")
        .doesNotContain("from two", "from the server", "quiet warning", "after closing");
    assertThat(two)
        .contains("[id-two]", "hello from two", "quiet warning of two", "two goes on")
        .doesNotContain("from one", "from the server", "of one");
    assertThat(server)
        .contains("hello from the server", "the server goes on")
        .containsOnlyOnce("one, after closing")
        .doesNotContain("hello from one", "hello from two", "two goes on");
    assertThat(output).contains("hello from one", "hello from two"); // the console
  }

  /** The part of a server. The applications have each their own copy of the classes, as in a WAR. */
  static class Tomcat {

    public static void main(String[] args) throws Exception {
      Path folder = Path.of(args[0]);
      Logger server = Logger.getLogger("server");
      server.info("hello from the server");

      Application one = new Application(folder, "one");
      Application two = new Application(folder, "two");
      for (Application application : List.of(one, two)) {
        application.log("app", Level.INFO, "hello from " + application.name);
        System.gc();
        application.log("quiet.inside", Level.WARNING, "quiet warning of " + application.name);
      }
      check(Thread.getDefaultUncaughtExceptionHandler() == null, "uncaught exception handler");
      check(
          System.getProperty("org.springframework.boot.logging.LoggingSystem") == null,
          "Spring Boot's property");

      one.log("app", Level.INFO, "last line of one");
      one.call("close");
      // On Windows it fails if the file is still open
      Files.move(folder.resolve("one/logs/one-0.log"), folder.resolve("one/logs/one-0.log.kept"));
      one.log("app", Level.INFO, "one, after closing");
      two.log("app", Level.INFO, "two goes on");
      server.info("the server goes on");
    }

    private static void check(boolean right, String what) {
      if (!right) {
        System.err.println("Changed: " + what);
        System.exit(3);
      }
    }
  }

  /** Below the one of the server, but with classes of its own, as in Tomcat. */
  static class ApplicationLoader extends URLClassLoader {
    ApplicationLoader(URL[] urls) {
      super(urls, ClassLoader.getSystemClassLoader());
    }

    @Override
    protected Class<?> loadClass(String name, boolean resolve) throws ClassNotFoundException {
      synchronized (getClassLoadingLock(name)) {
        Class<?> loaded = findLoadedClass(name);
        if (loaded == null && name.startsWith("dev.barrikeit.")) {
          loaded = findClass(name);
        }
        return loaded != null ? loaded : super.loadClass(name, resolve);
      }
    }
  }

  static class Application {
    private final String name;
    private final ClassLoader loader;

    Application(Path folder, String name) throws Exception {
      this.name = name;
      List<URL> urls = new ArrayList<>();
      urls.add(folder.resolve(name).toUri().toURL());
      for (String entry : System.getProperty("java.class.path").split(File.pathSeparator)) {
        urls.add(new File(entry).toURI().toURL());
      }
      loader = new ApplicationLoader(urls.toArray(URL[]::new));
      Supplier<String> id = () -> "id-" + name;
      inside(() -> config().getMethod("setRequestId", Supplier.class).invoke(null, id));
      inside(() -> check(config().getMethod("configureInContainer").invoke(null)));
    }

    private static Object check(Object configured) {
      if (!Boolean.TRUE.equals(configured)) {
        throw new IllegalStateException("No root logger of its own");
      }
      return configured;
    }

    private Class<?> config() throws Exception {
      return loader.loadClass(LoggerConfig.class.getName());
    }

    void call(String method) throws Exception {
      Method found = config().getMethod(method);
      inside(() -> found.invoke(null));
    }

    void log(String logger, Level level, String message) throws Exception {
      inside(
          () -> {
            Logger.getLogger(logger).log(level, message);
            return null;
          });
    }

    private void inside(java.util.concurrent.Callable<?> action) throws Exception {
      Thread thread = Thread.currentThread();
      ClassLoader server = thread.getContextClassLoader();
      thread.setContextClassLoader(loader);
      try {
        action.call();
      } finally {
        thread.setContextClassLoader(server);
      }
    }
  }

  // ---

  private String run(Class<?> main, String argument, List<String> options) throws Exception {
    List<String> command = new ArrayList<>();
    command.add(System.getProperty("java.home") + "/bin/java");
    command.addAll(options);
    command.add(main.getName());
    command.add(argument);
    Path output = folder.resolve("output.txt");
    ProcessBuilder builder = new ProcessBuilder(command);
    // The folder first: its logger.yaml is the one of the program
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
    String text = Files.readString(output);
    assertThat(process.exitValue()).as(text).isZero();
    return text;
  }

  private static void writeConfig(Path folder, String name, String quiet) throws Exception {
    Files.createDirectories(folder);
    Files.writeString(
        folder.resolve("logger.yaml"),
        """
        logging:
          level: INFO
          file:
            enabled: true
            path: "%s"
            name: %s
          levels:
            quiet: %s
        """
            .formatted(path(folder.resolve("logs")), name, quiet));
  }

  private static String path(Path path) {
    return path.toString().replace('\\', '/');
  }
}
