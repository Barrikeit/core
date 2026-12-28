package dev.barrikeit.core.rest;

import dev.barrikeit.core.exception.BadRequestException;
import dev.barrikeit.core.exception.BaseException;
import dev.barrikeit.core.exception.ConflictException;
import dev.barrikeit.core.exception.ForbiddenException;
import dev.barrikeit.core.exception.NotFoundException;
import dev.barrikeit.core.exception.UnauthorizedException;
import dev.barrikeit.core.exception.ValidationException;
import dev.barrikeit.core.util.validation.SearchParams;
import dev.barrikeit.core.web.filter.CorrelationIdFilter;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.ConstraintViolationException;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.sql.SQLException;
import java.util.Arrays;
import java.util.Locale;
import java.util.Objects;
import lombok.extern.slf4j.Slf4j;
import org.slf4j.MDC;
import org.springframework.beans.ConversionNotSupportedException;
import org.springframework.beans.TypeMismatchException;
import org.springframework.context.MessageSource;
import org.springframework.context.MessageSourceAware;
import org.springframework.context.MessageSourceResolvable;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.validation.FieldError;
import org.springframework.validation.ObjectError;
import org.springframework.web.ErrorResponse;
import org.springframework.web.HttpMediaTypeNotAcceptableException;
import org.springframework.web.HttpMediaTypeNotSupportedException;
import org.springframework.web.HttpRequestMethodNotSupportedException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.ServletRequestBindingException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.method.annotation.HandlerMethodValidationException;
import org.springframework.web.multipart.support.MissingServletRequestPartException;
import org.springframework.web.servlet.support.RequestContextUtils;
import org.springframework.web.util.UriUtils;

/**
 * Global exception handler — translates application exceptions to RFC 7807 {@code
 * application/problem+json} responses.
 *
 * <p>Handles both application-level exceptions (from the {@code exception} module) and Spring
 * Security exceptions (401 / 403) so all error responses share a consistent structure.
 *
 * <p>What the user typed is never logged or sent back: log lines carry field names, exception types
 * and unformatted messages only.
 *
 * <p>Messages that are keys, those starting with {@code exception.}, are translated to the language
 * of the request: first with the application's {@code MessageSource}, then with the English and
 * Spanish texts of this module.
 */
@Slf4j
@RestControllerAdvice
public class ExceptionController implements MessageSourceAware {

  /** By name, because an application may not have Spring Data. */
  private static final String SORT_RESOLVER =
      "org.springframework.data.web.SortHandlerMethodArgumentResolver";

  private MessageSource applicationTexts;

  @Override
  public void setMessageSource(MessageSource messageSource) {
    this.applicationTexts = messageSource;
  }

  // -------------------------------------------------------------------------
  // 400 — validation and bad request
  // -------------------------------------------------------------------------

  @ResponseStatus(HttpStatus.BAD_REQUEST)
  @ExceptionHandler(MethodArgumentNotValidException.class)
  public ProblemDetail handleValidation(MethodArgumentNotValidException ex, HttpServletRequest req) {
    log.debug(
        "ValidationException in: {}",
        ex.getBindingResult().getAllErrors().stream().map(ExceptionController::fieldName).toList());
    ProblemDetail problem = ProblemDetail.forStatus(HttpStatus.BAD_REQUEST);
    problem.setType(URI.create("urn:error:validation"));
    problem.setTitle("Validation failed");
    problem.setInstance(URI.create(req.getRequestURI()));
    problem.setProperty("correlationId", MDC.get(CorrelationIdFilter.MDC_KEY));
    problem.setProperty(
        "errors",
        ex.getBindingResult().getAllErrors().stream()
            .map(e -> new FieldProblem(fieldName(e), fieldMessage(e)))
            .toList());
    return problem;
  }

  @ResponseStatus(HttpStatus.BAD_REQUEST)
  @ExceptionHandler({BadRequestException.class, ValidationException.class})
  public ProblemDetail handleBadRequest(BaseException ex, HttpServletRequest req) {
    log.debug("{}: {}", ex.getClass().getSimpleName(), ex.getMessage());
    ProblemDetail problem = ProblemDetail.forStatus(HttpStatus.BAD_REQUEST);
    problem.setType(URI.create("urn:error:bad-request"));
    problem.setTitle(title(ex, problem, req));
    problem.setInstance(URI.create(req.getRequestURI()));
    problem.setProperty("correlationId", MDC.get(CorrelationIdFilter.MDC_KEY));
    return problem;
  }

  // -------------------------------------------------------------------------
  // 4xx — requests that Spring MVC could not map to a controller method
  // -------------------------------------------------------------------------

  /**
   * Wrong method (405), content type (415 / 406), malformed path or query value, missing parameter
   * or header (400).
   *
   * <p>Other client errors, such as an unreadable body or an unknown address, are recognised by
   * {@link #handleUnexpected}. They are not listed here because Spring refuses to start when a
   * subclass maps an exception that its parent already maps.
   */
  @ExceptionHandler({
    HttpRequestMethodNotSupportedException.class,
    HttpMediaTypeNotSupportedException.class,
    HttpMediaTypeNotAcceptableException.class,
    ServletRequestBindingException.class,
    MissingServletRequestPartException.class,
    TypeMismatchException.class
  })
  public ResponseEntity<ProblemDetail> handleInvalidRequest(Exception ex, HttpServletRequest req) {
    HttpHeaders headers = ex instanceof ErrorResponse er ? er.getHeaders() : HttpHeaders.EMPTY;
    HttpStatusCode status = clientError(ex);
    return ResponseEntity.status(status).headers(headers).body(clientProblem(ex, status, req));
  }

  /** The 4xx status an exception stands for, or null if it is a server error. */
  private static HttpStatusCode clientError(Exception ex) {
    if (ex instanceof ErrorResponse er) {
      return er.getStatusCode().is4xxClientError() ? er.getStatusCode() : null;
    }
    // The converse, a value the server cannot write, is a ConversionNotSupportedException
    boolean unreadable =
        (ex instanceof TypeMismatchException && !(ex instanceof ConversionNotSupportedException))
            || ex instanceof HttpMessageNotReadableException
            || ex instanceof ConstraintViolationException;
    return unreadable ? HttpStatus.BAD_REQUEST : null;
  }

  private static ProblemDetail clientProblem(
      Exception ex, HttpStatusCode status, HttpServletRequest req) {
    log.debug("Client error {}: {}", status.value(), ex.getClass().getSimpleName());
    HttpStatus known = HttpStatus.resolve(status.value());
    ProblemDetail problem = ProblemDetail.forStatus(status);
    problem.setType(URI.create("about:blank")); // Spring 7 no longer sends it by itself
    if (known != null) {
      // Spring 7 renamed these two. The clients still get the old names
      String name =
          switch (known) {
            case CONTENT_TOO_LARGE -> "PAYLOAD_TOO_LARGE";
            case UNPROCESSABLE_CONTENT -> "UNPROCESSABLE_ENTITY";
            default -> known.name();
          };
      String title =
          switch (known) {
            case CONTENT_TOO_LARGE -> "Payload Too Large";
            case UNPROCESSABLE_CONTENT -> "Unprocessable Entity";
            default -> known.getReasonPhrase();
          };
      problem.setType(
          URI.create("urn:error:" + name.toLowerCase(Locale.ROOT).replace('_', '-')));
      problem.setTitle(title);
    }
    problem.setDetail(malformedSearch(ex));
    problem.setInstance(URI.create(req.getRequestURI()));
    problem.setProperty("correlationId", MDC.get(CorrelationIdFilter.MDC_KEY));
    return problem;
  }

  /** The text of {@code @SearchParams}, already translated, or null if the error is another one. */
  private static String malformedSearch(Exception ex) {
    if (ex instanceof HandlerMethodValidationException invalid) {
      return invalid.getParameterValidationResults().stream()
          .filter(r -> r.getMethodParameter().hasParameterAnnotation(SearchParams.class))
          .flatMap(r -> r.getResolvableErrors().stream())
          .map(MessageSourceResolvable::getDefaultMessage)
          .findFirst()
          .orElse(null);
    }
    return null;
  }

  /**
   * The error for a sort such as {@code %s}, or null if the exception is about anything else.
   *
   * <p>Spring Data decodes the sort once more, before calling the controller. If it cannot, it throws
   * a plain {@code IllegalArgumentException}, which only its origin tells apart from a server error.
   */
  private static BadRequestException undecodableSort(Exception ex, HttpServletRequest req) {
    if (!(ex instanceof IllegalArgumentException)
        || Arrays.stream(ex.getStackTrace())
            .noneMatch(call -> call.getClassName().equals(SORT_RESOLVER))) {
      return null;
    }
    String sort =
        req.getParameterMap().values().stream()
            .flatMap(Arrays::stream)
            .filter(value -> Objects.equals(decodingError(value), ex.getMessage()))
            .flatMap(value -> Arrays.stream(value.split(",")))
            .filter(property -> decodingError(property) != null)
            .findFirst()
            .orElse(null);
    // If the client did not send it, it is a wrong default of the application
    return sort == null ? null : new BadRequestException("exception.search.invalid-sort", sort);
  }

  private static String decodingError(String value) {
    try {
      UriUtils.decode(value, StandardCharsets.UTF_8);
      return null;
    } catch (IllegalArgumentException e) {
      return e.getMessage();
    }
  }

  // -------------------------------------------------------------------------
  // 401 — authentication
  // -------------------------------------------------------------------------

  @ResponseStatus(HttpStatus.UNAUTHORIZED)
  @ExceptionHandler(UnauthorizedException.class)
  public ProblemDetail handleUnauthorized(UnauthorizedException ex, HttpServletRequest req) {
    log.debug("UnauthorizedException: {}", ex.getMessage());
    ProblemDetail problem = ProblemDetail.forStatus(HttpStatus.UNAUTHORIZED);
    problem.setType(URI.create("urn:error:unauthorized"));
    problem.setTitle("Unauthorized");
    problem.setDetail(translatedDetail(ex, req));
    problem.setInstance(URI.create(req.getRequestURI()));
    problem.setProperty("correlationId", MDC.get(CorrelationIdFilter.MDC_KEY));
    return problem;
  }

  // -------------------------------------------------------------------------
  // 403 — authorization
  // -------------------------------------------------------------------------

  @ResponseStatus(HttpStatus.FORBIDDEN)
  @ExceptionHandler(ForbiddenException.class)
  public ProblemDetail handleForbidden(ForbiddenException ex, HttpServletRequest req) {
    log.debug("ForbiddenException: {}", ex.getMessage());
    ProblemDetail problem = ProblemDetail.forStatus(HttpStatus.FORBIDDEN);
    problem.setType(URI.create("urn:error:forbidden"));
    problem.setTitle("Forbidden");
    problem.setDetail(translatedDetail(ex, req));
    problem.setInstance(URI.create(req.getRequestURI()));
    problem.setProperty("correlationId", MDC.get(CorrelationIdFilter.MDC_KEY));
    return problem;
  }

  // -------------------------------------------------------------------------
  // 404 — not found
  // -------------------------------------------------------------------------

  @ResponseStatus(HttpStatus.NOT_FOUND)
  @ExceptionHandler(NotFoundException.class)
  public ProblemDetail handleNotFound(NotFoundException ex, HttpServletRequest req) {
    log.debug("NotFoundException: {}", ex.getMessage());
    ProblemDetail problem = ProblemDetail.forStatus(HttpStatus.NOT_FOUND);
    problem.setType(URI.create("urn:error:not-found"));
    problem.setTitle(title(ex, problem, req));
    problem.setInstance(URI.create(req.getRequestURI()));
    problem.setProperty("correlationId", MDC.get(CorrelationIdFilter.MDC_KEY));
    return problem;
  }

  // -------------------------------------------------------------------------
  // 409 — conflict
  // -------------------------------------------------------------------------

  @ResponseStatus(HttpStatus.CONFLICT)
  @ExceptionHandler(ConflictException.class)
  public ProblemDetail handleConflict(ConflictException ex, HttpServletRequest req) {
    log.debug("ConflictException: {}", ex.getMessage());
    return conflict(ex, req);
  }

  private ProblemDetail conflict(ConflictException ex, HttpServletRequest req) {
    ProblemDetail problem = ProblemDetail.forStatus(HttpStatus.CONFLICT);
    problem.setType(URI.create("urn:error:conflict"));
    problem.setTitle(title(ex, problem, req));
    problem.setInstance(URI.create(req.getRequestURI()));
    problem.setProperty("correlationId", MDC.get(CorrelationIdFilter.MDC_KEY));
    return problem;
  }

  /**
   * The error for a broken unique or foreign key, or null if the exception is about anything else.
   *
   * <p>{@link #handleUnexpected} calls it, instead of listing the exception above, for the reason
   * given in {@link #handleInvalidRequest}. The database's own message is not used: it quotes the
   * query, the names of tables and constraints, and what the user typed.
   */
  private static ConflictException brokenKey(Exception ex) {
    for (Throwable cause = ex; cause != null; cause = cause.getCause()) {
      if (cause instanceof SQLException sql && sql.getSQLState() != null) {
        String key =
            switch (sql.getSQLState()) {
              case "23505" -> "exception.data.duplicate";
              case "23001", "23503", "23506" -> "exception.data.related";
              case "23000" -> brokenMySqlKey(sql.getErrorCode());
              default -> null;
            };
        if (key != null) {
          return new ConflictException(key);
        }
      }
    }
    return null;
  }

  /** MySQL has a single state for all integrity errors; only its own code tells them apart. */
  private static String brokenMySqlKey(int errorCode) {
    return switch (errorCode) {
      case 1062, 1586 -> "exception.data.duplicate";
      case 1216, 1217, 1451, 1452 -> "exception.data.related";
      default -> null;
    };
  }

  // -------------------------------------------------------------------------
  // 500 — unexpected
  // -------------------------------------------------------------------------

  @ExceptionHandler(Exception.class)
  public ProblemDetail handleUnexpected(Exception ex, HttpServletRequest req) {
    HttpStatusCode clientError = clientError(ex);
    if (clientError != null) {
      return clientProblem(ex, clientError, req);
    }
    BadRequestException undecodableSort = undecodableSort(ex, req);
    if (undecodableSort != null) {
      return handleBadRequest(undecodableSort, req);
    }
    ConflictException brokenKey = brokenKey(ex);
    if (brokenKey != null) {
      log.debug("{}: {}", ex.getClass().getSimpleName(), brokenKey.getMessage());
      return conflict(brokenKey, req);
    }
    log.error("UnhandledException", ex);
    ProblemDetail problem = ProblemDetail.forStatus(HttpStatus.INTERNAL_SERVER_ERROR);
    problem.setType(URI.create("urn:error:internal"));
    problem.setTitle("Internal Server Error");
    problem.setInstance(URI.create(req.getRequestURI()));
    problem.setProperty("correlationId", MDC.get(CorrelationIdFilter.MDC_KEY));
    return problem;
  }

  // -------------------------------------------------------------------------
  // Texts for the client
  // -------------------------------------------------------------------------

  private String title(BaseException ex, ProblemDetail problem, HttpServletRequest req) {
    if (!ex.isI18nKey()) {
      return ex.getFormattedMessage();
    }
    String text = translate(ex, req);
    return text != null ? text : HttpStatus.valueOf(problem.getStatus()).getReasonPhrase();
  }

  /** Only a translated key is sent: other messages of a 401 or 403 were written for the log. */
  private String translatedDetail(BaseException ex, HttpServletRequest req) {
    return ex.isI18nKey() ? translate(ex, req) : null;
  }

  /** The text for a message that is a key, or null if nobody has one that can be used. */
  private String translate(BaseException ex, HttpServletRequest req) {
    return ClientTexts.translate(
        applicationTexts, ex.getMessage(), ex.getMessageArgs(), RequestContextUtils.getLocale(req));
  }

  // -------------------------------------------------------------------------
  // Inner record for field-level validation errors
  // -------------------------------------------------------------------------

  public record FieldProblem(String field, String message) {}

  private static String fieldName(ObjectError error) {
    return error instanceof FieldError fe ? fe.getField() : error.getObjectName();
  }

  /** The message of a value that could not be converted quotes that value. */
  private static String fieldMessage(ObjectError error) {
    return error instanceof FieldError fe && fe.isBindingFailure()
        ? "Invalid value"
        : error.getDefaultMessage();
  }
}
