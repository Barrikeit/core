package dev.barrikeit.core.security;

import dev.barrikeit.core.security.config.SecurityConfiguration;
import dev.barrikeit.core.security.config.SecurityExceptionHandler;
import dev.barrikeit.core.security.config.SecurityProperties;
import dev.barrikeit.core.security.data.entity.BasicUserDetails;
import dev.barrikeit.core.security.service.BasicUserDetailsService;
import dev.barrikeit.core.security.service.UserSessionService;
import dev.barrikeit.core.security.util.JwtUtil;
import java.util.List;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.persistence.autoconfigure.EntityScan;
import org.springframework.context.annotation.Configuration;
import org.springframework.data.jpa.repository.config.EnableJpaRepositories;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.userdetails.UsernameNotFoundException;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RestController;

/** A small application that uses the library the way a real one does. */
@SpringBootApplication(scanBasePackages = "dev.barrikeit")
@EntityScan("dev.barrikeit.core.security.data.entity")
@EnableJpaRepositories("dev.barrikeit.core.security.data.repository")
class TestApp {

  static final String PASSWORD = "Abcdef1@!";
  static final UUID USER_ID = UUID.fromString("11111111-1111-1111-1111-111111111111");

  static BasicUserDetails user(boolean banned) {
    return new BasicUserDetails(
        USER_ID,
        "alice",
        new BCryptPasswordEncoder(4).encode(PASSWORD),
        true,
        banned,
        List.of(new SimpleGrantedAuthority("US")),
        List.of());
  }

  @Service
  static class Users extends BasicUserDetailsService {
    volatile boolean banned;

    Users() {
      super(new BCryptPasswordEncoder(4));
    }

    @Override
    protected BasicUserDetails loadDetails(String username) {
      if (!"alice".equals(username)) throw new UsernameNotFoundException(username);
      return user(banned);
    }

    @Override
    protected BasicUserDetails loadDetailsByCode(UUID id) {
      return user(banned);
    }
  }

  @Configuration
  @EnableWebSecurity
  @ConditionalOnProperty(name = "security.enabled", matchIfMissing = true)
  static class Security extends SecurityConfiguration {
    @Value("${test.admin-authority:}")
    String adminAuthority = "";

    Security(
        SecurityProperties props,
        SecurityExceptionHandler handler,
        JwtUtil jwtUtil,
        UserSessionService sessions) {
      super(props, handler, jwtUtil, sessions);
    }

    @Override
    protected String[] publicEndpoints() {
      return new String[] {"/api/v1/auth/**", "/open/**"};
    }

    @Override
    protected String[] adminEndpoints() {
      return new String[] {"/admin"};
    }

    @Override
    protected String adminAuthority() {
      return adminAuthority.isEmpty() ? super.adminAuthority() : adminAuthority;
    }
  }

  @RestController
  static class Endpoints {
    @GetMapping("/private")
    String secret() {
      return "secret";
    }

    @GetMapping("/admin")
    String admin() {
      return "admin";
    }

    @GetMapping("/open/{id}")
    String open(@PathVariable("id") UUID id) {
      return id.toString();
    }
  }
}
