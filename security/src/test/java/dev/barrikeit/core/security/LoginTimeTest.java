package dev.barrikeit.core.security;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.startsWith;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;

import dev.barrikeit.core.exception.UnauthorizedException;
import dev.barrikeit.core.security.data.entity.BasicUserDetails;
import dev.barrikeit.core.security.service.BasicUserDetailsService;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.security.core.userdetails.UsernameNotFoundException;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;

/** The time of an answer must not tell whether a username exists. */
class LoginTimeTest {

  private final PasswordEncoder encoder = spy(new BCryptPasswordEncoder(4));

  @Test
  void anUnknownUserCostsOnePasswordCheckLikeAKnownOne() {
    BasicUserDetailsService users = new Users();
    verifyNoInteractions(encoder); // it can be null in an application that never uses it

    for (int i = 1; i <= 2; i++) {
      assertRefused(users, "nobody");
      verify(encoder, times(i)).matches(eq("typed"), startsWith("$2a$04$"));
    }
    verify(encoder, times(1)).encode(any()); // only the first time

    assertRefused(users, "alice");
    verify(encoder, times(3)).matches(eq("typed"), startsWith("$2a$04$"));
  }

  private static void assertRefused(BasicUserDetailsService users, String username) {
    assertThatThrownBy(() -> users.authenticate(username, "typed"))
        .isInstanceOf(UnauthorizedException.class)
        .hasMessageContaining("exception.auth.bad-credentials");
  }

  private class Users extends BasicUserDetailsService {
    Users() {
      super(encoder);
    }

    @Override
    protected BasicUserDetails loadDetails(String username) {
      if (!"alice".equals(username)) throw new UsernameNotFoundException(username);
      return TestApp.user(false);
    }

    @Override
    protected BasicUserDetails loadDetailsByCode(UUID id) {
      return TestApp.user(false);
    }
  }
}
