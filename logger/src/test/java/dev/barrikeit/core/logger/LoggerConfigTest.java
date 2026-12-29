package dev.barrikeit.core.logger;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.ByteArrayOutputStream;
import java.io.PrintStream;
import java.lang.ref.WeakReference;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.logging.Handler;
import java.util.logging.Level;
import java.util.logging.LogRecord;
import java.util.logging.Logger;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/** The log of a program that owns its JVM. */
class LoggerConfigTest {

  @TempDir Path folder;

  private final PrintStream out = System.out;
  private final Handler[] handlers = Logger.getLogger("").getHandlers();
  private final ClassLoader loader = Thread.currentThread().getContextClassLoader();
  private final ByteArrayOutputStream console = new ByteArrayOutputStream();

  @BeforeEach
  void captureTheConsole() {
    System.setOut(new PrintStream(console, true, StandardCharsets.UTF_8));
  }

  @AfterEach
  void restore() {
    LoggerConfig.close();
    LoggerConfig.setRequestId(() -> null);
    Logger root = Logger.getLogger("");
    for (Handler handler : root.getHandlers()) root.removeHandler(handler);
    for (Handler handler : handlers) root.addHandler(handler);
    root.setLevel(Level.INFO);
    Thread.currentThread().setContextClassLoader(loader);
    System.setOut(out);
  }

  /** Java keeps loggers weakly: one that nobody holds is forgotten, and its level with it. */
  @Test
  void theLevelsOutliveAGarbageCollection() throws Exception {
    configure("  levels:\n    gc.quiet: ERROR\n    gc.chatty: DEBUG\n");
    // This one shows that the collector has taken the loggers that nobody holds
    WeakReference<Logger> unheld = new WeakReference<>(withLevel("gc.unheld"));
    for (int i = 0; i < 100 && unheld.get() != null; i++) {
      System.gc();
      Thread.sleep(20);
    }
    assertThat(unheld.get()).isNull();
    assertThat(Logger.getLogger("gc.unheld").getLevel()).isNull();

    assertThat(Logger.getLogger("gc.quiet").getLevel()).isEqualTo(Level.SEVERE);
    assertThat(Logger.getLogger("gc.quiet.inside").isLoggable(Level.WARNING)).isFalse();
    assertThat(Logger.getLogger("gc.chatty.inside").isLoggable(Level.FINE)).isTrue();
    assertThat(Logger.getLogger("gc.other").isLoggable(Level.FINE)).isFalse();
  }

  private static Logger withLevel(String name) {
    Logger logger = Logger.getLogger(name);
    logger.setLevel(Level.SEVERE);
    return logger;
  }

  @Test
  void theIdOfTheRequestIsInTheFileAndInTheConsole() throws Exception {
    ThreadLocal<String> request = new ThreadLocal<>();
    configure("");
    LoggerConfig.setRequestId(request::get);
    Logger logger = Logger.getLogger("ids");

    logger.info("outside");
    request.set("abc-123");
    logger.info("inside");
    Thread other = new Thread(() -> logger.info("another thread"), "other");
    other.start();
    other.join();

    for (String log : new String[] {file(), console.toString(StandardCharsets.UTF_8)}) {
      log = log.replaceAll("\u001B\\[[0-9;]*m", "");
      assertThat(log.lines().filter(line -> line.contains("ids")))
          .satisfiesExactly(
              line -> assertThat(line).containsPattern("--- \\[main] ids +- outside$"),
              line -> assertThat(line).containsPattern("--- \\[main] \\[abc-123] ids +- inside$"),
              line -> assertThat(line).containsPattern("--- \\[other] ids +- another thread$"));
    }
  }

  /** 2048 MB did not fit in the number of bytes, and 0 is no limit. */
  @ParameterizedTest
  @ValueSource(strings = {"2048", "4096", "2147483647", "0", "-1"})
  void anySizeWorks(String size) throws Exception {
    configure("", "    max-size-mb: " + size + "\n");
    for (int i = 0; i < 20; i++) Logger.getLogger("size").info("line " + i);
    assertThat(file()).contains("line 0", "line 19");
    assertThat(folder.resolve("logs/test-1.log")).doesNotExist();
  }

  @Test
  void closingReleasesTheFileAndNotTheConsole() throws Exception {
    configure("");
    Logger.getLogger("close").info("before");
    assertThat(folder.resolve("logs/test-0.log.lck")).exists();
    LoggerConfig.close();
    LoggerConfig.close(); // no harm

    Logger.getLogger("close").info("after");
    System.out.println("the console still works");
    assertThat(file()).contains("before").doesNotContain("after");
    assertThat(console.toString(StandardCharsets.UTF_8)).contains("the console still works");
    assertThat(folder.resolve("logs/test-0.log.lck")).doesNotExist();
    Files.delete(folder.resolve("logs/test-0.log")); // on Windows it fails if it is open
  }

  @Test
  void configuringAgainDoesNotRepeatTheLines() throws Exception {
    configure("");
    LoggerConfig.configure();
    Logger.getLogger("twice").info("once");
    assertThat(file().lines().filter(line -> line.endsWith("- once"))).hasSize(1);
  }

  @Test
  void theDateIsTheOneOfTheRecord() {
    LogRecord record = new LogRecord(Level.INFO, "x");
    record.setInstant(Instant.parse("2001-02-03T12:00:00Z"));
    assertThat(new LoggerFormatter().format(record)).contains("2001-02-0");
  }

  private void configure(String levels) throws Exception {
    configure(levels, "");
  }

  private void configure(String levels, String file) throws Exception {
    Files.writeString(
        folder.resolve("logger.yaml"),
        "logging:\n  level: INFO\n  file:\n    enabled: true\n    path: \""
            + folder.resolve("logs").toString().replace('\\', '/')
            + "\"\n    name: test\n"
            + file
            + levels);
    Thread.currentThread()
        .setContextClassLoader(new URLClassLoader(new URL[] {folder.toUri().toURL()}, null));
    LoggerConfig.configure();
  }

  private String file() throws Exception {
    return Files.readString(folder.resolve("logs/test-0.log"));
  }
}
