package dev.barrikeit.core.rest;

import static org.assertj.core.api.Assertions.assertThat;

import dev.barrikeit.core.validation.Alphanumeric;
import dev.barrikeit.core.validation.Password;
import dev.barrikeit.core.validation.SafeInput;
import jakarta.validation.Validation;
import jakarta.validation.Validator;
import jakarta.validation.ValidatorFactory;
import java.io.IOException;
import java.io.StringReader;
import java.util.Locale;
import java.util.PropertyResourceBundle;
import java.util.ResourceBundle;
import org.hibernate.validator.messageinterpolation.ResourceBundleMessageInterpolator;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.context.i18n.LocaleContextHolder;
import org.springframework.validation.beanvalidation.LocalValidatorFactoryBean;

/** The texts of the validation module, which has no tests of its own. */
class ValidationTextsTest {

  record Form(@Password String password, @Alphanumeric String name, @SafeInput String note) {}

  private static final Form WRONG = new Form("x", "-", "<");

  private static final String[] ENGLISH = {
    "password: must have at least 8 characters, with a digit, an uppercase letter, a lowercase letter"
        + " and one of @#$%^&+=, and no spaces",
    "name: must contain only letters and digits",
    "note: must contain only letters, digits and the characters @#$%^&+="
  };

  private static final String[] SPANISH = {
    "password: debe tener al menos 8 caracteres, con un número, una mayúscula, una minúscula y uno de"
        + " @#$%^&+=, y sin espacios",
    "name: solo puede contener letras y números",
    "note: solo puede contener letras, números y los caracteres @#$%^&+="
  };

  private Locale serverLanguage;

  /** Nobody must get Spanish because the server is Spanish. */
  @BeforeEach
  void spanishServer() {
    serverLanguage = Locale.getDefault();
    Locale.setDefault(Locale.of("es", "ES"));
  }

  @AfterEach
  void restore() {
    Locale.setDefault(serverLanguage);
    LocaleContextHolder.resetLocaleContext();
  }

  private static String[] messages(Validator validator) {
    return validator.validate(WRONG).stream()
        .map(violation -> violation.getPropertyPath() + ": " + violation.getMessage())
        .toArray(String[]::new);
  }

  @Test
  void theTextsAreInTheLanguageOfTheRequest() {
    try (LocalValidatorFactoryBean validator = new LocalValidatorFactoryBean()) {
      validator.afterPropertiesSet();
      for (String language : new String[] {"en", "en-GB", "es", "es-MX"}) {
        LocaleContextHolder.setLocale(Locale.forLanguageTag(language));
        assertThat(messages(validator))
            .as(language)
            .containsExactlyInAnyOrder(language.startsWith("es") ? SPANISH : ENGLISH);
      }
    }
  }

  @Test
  void theTextsOfTheApplicationWin() throws IOException {
    ResourceBundle own =
        new PropertyResourceBundle(new StringReader("validation.password.invalid=ours"));
    try (ValidatorFactory factory =
        Validation.byDefaultProvider()
            .configure()
            .messageInterpolator(new ResourceBundleMessageInterpolator(locale -> own))
            .buildValidatorFactory()) {
      assertThat(messages(factory.getValidator()))
          .containsExactlyInAnyOrder("password: ours", SPANISH[1], SPANISH[2]);
    }
  }
}
