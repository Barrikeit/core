package dev.barrikeit.core.rest;

import java.nio.charset.StandardCharsets;
import java.util.Locale;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.MessageSource;
import org.springframework.context.i18n.LocaleContextHolder;
import org.springframework.context.support.ResourceBundleMessageSource;
import org.springframework.util.StringUtils;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;
import org.springframework.web.servlet.support.RequestContextUtils;

/**
 * The texts that core sends to clients: first those of the application's {@code MessageSource}, then
 * the English and Spanish ones of this module. Other languages get English.
 */
@Slf4j
public final class ClientTexts {

  private static final MessageSource CORE_TEXTS = coreTexts();

  private ClientTexts() {
    throw new IllegalStateException("ClientTexts class");
  }

  /** The text for a key in the language of the current request, or null if nobody has one. */
  public static String forCurrentRequest(String key) {
    if (RequestContextHolder.getRequestAttributes() instanceof ServletRequestAttributes current) {
      return translate(
          RequestContextUtils.findWebApplicationContext(current.getRequest()),
          key,
          null,
          RequestContextUtils.getLocale(current.getRequest()));
    }
    return translate(null, key, null, LocaleContextHolder.getLocale());
  }

  /** The text for a key, or null if nobody has one that can be used. */
  static String translate(
      MessageSource applicationTexts, String key, Object[] args, Locale locale) {
    for (MessageSource texts : new MessageSource[] {applicationTexts, CORE_TEXTS}) {
      if (texts == null) {
        continue;
      }
      try {
        String text = texts.getMessage(key, args, null, locale);
        // With useCodeAsDefaultMessage, a MessageSource answers the key when it has no text
        if (StringUtils.hasText(text) && !text.equals(key)) {
          return text;
        }
      } catch (RuntimeException e) {
        log.warn("The text for {} has a wrong format", key);
      }
    }
    log.warn("There is no text for {}", key);
    return null;
  }

  private static MessageSource coreTexts() {
    ResourceBundleMessageSource texts = new ResourceBundleMessageSource();
    texts.setBundleClassLoader(ClientTexts.class.getClassLoader());
    texts.setBasename("dev/barrikeit/core/rest/errors");
    texts.setDefaultEncoding(StandardCharsets.UTF_8.name());
    texts.setFallbackToSystemLocale(false); // other languages get English, not the server's
    return texts;
  }
}
