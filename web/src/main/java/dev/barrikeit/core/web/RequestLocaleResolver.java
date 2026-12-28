package dev.barrikeit.core.web;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.stream.Stream;
import org.springframework.http.HttpHeaders;
import org.springframework.web.servlet.LocaleResolver;

/**
 * The language of a request's texts: the one in {@code ?language=}, or else in {@code
 * Accept-Language}. It is not remembered, for applications without an HTTP session.
 *
 * <p>The answer is always one of the application's languages: the fallback for any other, whatever
 * the server's own language is. To use it, define it as the bean {@code localeResolver}.
 */
public class RequestLocaleResolver implements LocaleResolver {

  private static final String PARAMETER = "language";

  private final Locale fallback;
  private final List<Locale> languages;

  /**
   * @param fallback the language of the requests that ask for none, or for one without texts
   * @param others the other languages that have texts
   */
  public RequestLocaleResolver(Locale fallback, Locale... others) {
    this.fallback = fallback;
    this.languages = Stream.concat(Stream.of(fallback), Stream.of(others)).toList();
  }

  @Override
  public Locale resolveLocale(HttpServletRequest request) {
    String language = request.getParameter(PARAMETER);
    if (language == null) {
      // Not request.getLocale(): without the header it answers the server's own language
      language = String.join(",", Collections.list(request.getHeaders(HttpHeaders.ACCEPT_LANGUAGE)));
    }
    try {
      Locale found = Locale.lookup(Locale.LanguageRange.parse(language), languages);
      return found != null ? found : fallback;
    } catch (IllegalArgumentException e) { // not a list of languages
      return fallback;
    }
  }

  @Override
  public void setLocale(HttpServletRequest request, HttpServletResponse response, Locale locale) {
    throw new UnsupportedOperationException("The language is chosen in each request");
  }
}
