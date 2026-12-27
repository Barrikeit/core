package dev.barrikeit.core.util.validation;

import jakarta.validation.ConstraintValidator;
import jakarta.validation.ConstraintValidatorContext;
import dev.barrikeit.core.filter.constants.UtilConstants;
import java.util.ResourceBundle;
import org.springframework.context.i18n.LocaleContextHolder;

public class SearchParamsValidator implements ConstraintValidator<SearchParams, String> {

  private static final String TEXTS = "dev/barrikeit/core/filter/validation";

  private boolean useCoreText;

  @Override
  public void initialize(SearchParams constraint) {
    useCoreText = constraint.message().isEmpty();
  }

  @Override
  public boolean isValid(String value, ConstraintValidatorContext context) {
    // Si la cadena es un espacio en blanco o esta vacia la cadena es valida.
    if (value == null || value.isBlank()) {
      return true;
    }

    // En cualquier otro caso valida el contenido de la cadena
    boolean valid = validarCadena(value);
    if (!valid && useCoreText) {
      context.disableDefaultConstraintViolation();
      context.buildConstraintViolationWithTemplate(coreText()).addConstraintViolation();
    }
    return valid;
  }

  /**
   * Not in a {@code ValidationMessages} file: Bean Validation reads those with a fallback to the
   * server's language, so on a Spanish server a French request would get Spanish instead of English.
   */
  private static String coreText() {
    return ResourceBundle.getBundle(
            TEXTS,
            LocaleContextHolder.getLocale(),
            SearchParamsValidator.class.getClassLoader(),
            ResourceBundle.Control.getNoFallbackControl(
                ResourceBundle.Control.FORMAT_PROPERTIES))
        .getString("search-params.invalid");
  }

  private boolean validarParametro(String value) {
    return value.matches(UtilConstants.EXPRESION_REGULAR_PARAMETROS);
  }

  private boolean validarCadena(String value) {
    String[] array = value.split(UtilConstants.SEPARADOR_CAMPOS_BUSQUEDA);
    boolean result = true;
    for (String s : array) {
      if (!validarParametro(s)) {
        result = false;
        break;
      }
    }
    return result;
  }
}
