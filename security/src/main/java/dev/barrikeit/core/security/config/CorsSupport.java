package dev.barrikeit.core.security.config;

import java.util.Arrays;
import java.util.List;
import org.springframework.web.cors.CorsConfiguration;
import org.springframework.web.cors.CorsConfigurationSource;
import org.springframework.web.cors.UrlBasedCorsConfigurationSource;

/** Turns {@code security.cors} into Spring's CORS configuration, for both base classes. */
final class CorsSupport {

  private static final String EVERYWHERE = "/**";

  private CorsSupport() {
    throw new IllegalStateException("CorsSupport class");
  }

  /** Without {@code security.cors.enabled=true}, every cross-origin request is refused. */
  static CorsConfigurationSource source(
      SecurityProperties.CorsProperties cors, boolean credentials) {
    CorsConfiguration configuration = new CorsConfiguration(); // allows no origin
    String pattern = EVERYWHERE;

    if (cors != null && Boolean.TRUE.equals(cors.getEnabled())) {
      SecurityProperties.CorsProperties.Allowed allowed = cors.getAllowed();
      if (allowed != null) {
        List<String> origins = split(allowed.getOrigins());
        if (credentials) {
          configuration.setAllowedOriginPatterns(origins); // "*" is not valid as an origin here
          configuration.setAllowCredentials(true);
        } else {
          configuration.setAllowedOrigins(origins);
        }
        configuration.setAllowedMethods(split(allowed.getMethods()));
        configuration.setAllowedHeaders(split(allowed.getHeaders()));
      }
      if (cors.getPath() != null && cors.getPath().getPattern() != null) {
        pattern = cors.getPath().getPattern();
      }
    }

    UrlBasedCorsConfigurationSource source = new UrlBasedCorsConfigurationSource();
    source.registerCorsConfiguration(pattern, configuration);
    return source;
  }

  private static List<String> split(String csv) {
    if (csv == null) {
      return List.of();
    }
    return Arrays.stream(csv.split(",")).map(String::trim).filter(s -> !s.isEmpty()).toList();
  }
}
