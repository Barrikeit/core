package dev.barrikeit.core.monitoring;

import org.aspectj.lang.ProceedingJoinPoint;
import org.aspectj.lang.annotation.Around;
import org.aspectj.lang.annotation.Aspect;
import org.aspectj.lang.annotation.Pointcut;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Logs, at DEBUG level, when the methods of an application's repositories, services and REST
 * controllers start and end. Each line has the name of the class that declares the method as its
 * logger.
 *
 * <p>Arguments, results and exception messages are left out: they carry what the user typed,
 * passwords and emails included. Exceptions are only named, because {@code ExceptionController}
 * logs them.
 *
 * <p>It does nothing by itself. An application chooses its packages, and the profiles in which it
 * wants the lines, with a class that must repeat {@code @Aspect}:
 *
 * <pre>
 * {@literal @}Aspect
 * {@literal @}Component
 * {@literal @}Profile({"dev", "prod"})
 * public class ApplicationLoggingAspect extends LoggingAspect {
 *
 *     {@literal @}Override
 *     {@literal @}Pointcut("within(com.example.service..*) || within(com.example.rest..*)")
 *     public void applicationPackages() {}
 * }
 * </pre>
 */
@Aspect
public abstract class LoggingAspect {

  /**
   * The packages of the application whose components are logged, in the {@code @Pointcut} of the
   * method that implements this one.
   */
  public abstract void applicationPackages();

  @Pointcut(
      "within(@org.springframework.stereotype.Repository *)"
          + " || within(@org.springframework.stereotype.Service *)"
          + " || within(@org.springframework.web.bind.annotation.RestController *)")
  public void springComponents() {}

  @Around("applicationPackages() && springComponents()")
  public Object logAround(ProceedingJoinPoint joinPoint) throws Throwable {
    Logger log = LoggerFactory.getLogger(joinPoint.getSignature().getDeclaringTypeName());
    if (log.isDebugEnabled()) {
      log.debug("Enter: {}()", joinPoint.getSignature().getName());
    }
    try {
      Object result = joinPoint.proceed();
      if (log.isDebugEnabled()) {
        log.debug("Exit: {}()", joinPoint.getSignature().getName());
      }
      return result;
    } catch (Throwable e) {
      if (log.isDebugEnabled()) {
        log.debug(
            "Exit: {}() with exception = {}",
            joinPoint.getSignature().getName(),
            e.getClass().getSimpleName());
      }
      throw e;
    }
  }
}
