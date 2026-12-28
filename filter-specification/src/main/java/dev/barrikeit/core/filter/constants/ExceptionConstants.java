package dev.barrikeit.core.filter.constants;

/**
 * Error messages of the generic CRUD / filter framework. Those that start with {@code exception.} are
 * keys: their texts are in the {@code rest} module, whose {@code ExceptionController} translates them.
 */
public final class ExceptionConstants {
  private ExceptionConstants() {
    throw new IllegalStateException("Constants class");
  }

  public static final String NOT_FOUND = "Not found Exception";
  public static final String ERROR_NO_SUCH_MERTHOD = "Method {0} doesn't exist for class {1}";
  public static final String ERROR_DUPLICATE = "exception.data.duplicate";
  public static final String ERROR_GENERATED_ID = "exception.data.generated-id";
  public static final String ERROR_INVALID_SEARCH_OPERATION =
      "exception.search.invalid-operator";
  public static final String ERROR_INVALID_FILTER = "exception.search.invalid-filter";
  public static final String ERROR_INVALID_SORT = "exception.search.invalid-sort";
  public static final String ERROR_PAGE_TOO_HIGH = "exception.search.page-too-high";
}
