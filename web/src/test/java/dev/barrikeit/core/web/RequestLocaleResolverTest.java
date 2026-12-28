package dev.barrikeit.core.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.Locale;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.mock.web.MockHttpServletRequest;

class RequestLocaleResolverTest {

  private final Locale server = Locale.getDefault();
  private final RequestLocaleResolver resolver =
      new RequestLocaleResolver(Locale.ENGLISH, Locale.of("es"));

  @AfterEach
  void restore() {
    Locale.setDefault(server);
  }

  @ParameterizedTest
  @CsvSource(
      delimiter = '|',
      nullValues = "none",
      value = {
        "es|none|es",
        "es|en|es",
        "en|es|en",
        "es-MX|en|es",
        "fr|es|en",
        "''|es|en",
        "%%|es|en",
        "none|none|en",
        "none|es-MX|es",
        "none|fr, es;q=0.5|es",
        "none|es;q=0.2, en|en",
        "none|fr|en",
        "none|*|en",
        "none|%%|en"
      })
  void theParameterWinsOverTheHeaderAndOtherLanguagesGetTheFallback(
      String parameter, String header, String expected) {
    for (Locale other : new Locale[] {Locale.ENGLISH, Locale.of("es", "ES"), Locale.FRANCE}) {
      Locale.setDefault(other);
      assertThat(resolver.resolveLocale(request(parameter, header)))
          .isEqualTo(Locale.of(expected));
    }
  }

  @Test
  void theApplicationChoosesItsLanguages() {
    var french = new RequestLocaleResolver(Locale.FRENCH, Locale.GERMAN, Locale.ITALIAN);

    assertThat(french.resolveLocale(request("it", null))).isEqualTo(Locale.ITALIAN);
    assertThat(french.resolveLocale(request(null, "de-AT"))).isEqualTo(Locale.GERMAN);
    assertThat(french.resolveLocale(request("en", null))).isEqualTo(Locale.FRENCH);
    assertThat(new RequestLocaleResolver(Locale.FRENCH).resolveLocale(request("it", null)))
        .isEqualTo(Locale.FRENCH);
  }

  @Test
  void theLanguageCannotBeKept() {
    assertThatThrownBy(() -> resolver.setLocale(request(null, null), null, Locale.ENGLISH))
        .isInstanceOf(UnsupportedOperationException.class);
  }

  private static MockHttpServletRequest request(String parameter, String header) {
    var request = new MockHttpServletRequest();
    if (parameter != null) request.setParameter("language", parameter);
    if (header != null) request.addHeader("Accept-Language", header);
    return request;
  }
}
