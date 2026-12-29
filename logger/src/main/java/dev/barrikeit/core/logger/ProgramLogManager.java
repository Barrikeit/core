package dev.barrikeit.core.logger;

import java.util.logging.LogManager;

/**
 * Lets a program write its log until it has finished. {@link #reset} closes the log, and is called by
 * Java as soon as the JVM begins to stop, at the same time as the program does its own closing, and by
 * an embedded Tomcat when it stops or cannot start, before the reason is written.
 *
 * <p>Public because Java creates it. {@link LoggerConfig#configureUntilClosed()} installs it.
 */
public class ProgramLogManager extends LogManager {

  @Override
  public void reset() {
    if (!LoggerConfig.isClosedByProgram()) {
      super.reset();
    }
  }
}
