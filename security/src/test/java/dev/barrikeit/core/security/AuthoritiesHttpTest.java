package dev.barrikeit.core.security;

import static org.assertj.core.api.Assertions.assertThat;

import dev.barrikeit.core.security.data.entity.BasicUserDetails;
import dev.barrikeit.core.security.service.UserSessionService;
import dev.barrikeit.core.security.util.JwtUtil;
import java.time.OffsetDateTime;
import java.util.Arrays;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.security.core.authority.SimpleGrantedAuthority;

/** An application whose {@code adminEndpoints()} need a fine-grained authority. */
@SpringBootTest(
    classes = TestApp.class,
    webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
    properties = {
      "spring.datasource.url=jdbc:h2:mem:authorities;DB_CLOSE_DELAY=-1",
      "test.admin-authority=ADM_SEC"
    })
class AuthoritiesHttpTest extends HttpTestBase {

  @Autowired JwtUtil jwtUtil;
  @Autowired UserSessionService sessions;

  @Test
  void onlyWhoHasItOpensThem() throws Exception {
    assertThat(adminStatus("USR", "USR_RPT", "ADM_SEC")).isEqualTo(200);
    assertThat(adminStatus("ADM", "ADM_EV")).isEqualTo(403);
    assertThat(adminStatus("ADM")).isEqualTo(403);
  }

  @Test
  void aRefreshTokenDoesNotOpenThem() throws Exception {
    String jti = UUID.randomUUID().toString();
    store(jti);
    assertThat(status(jwtUtil.generateRefreshToken(user("ADM", "ADM_SEC"), jti))).isEqualTo(401);
  }

  @Test
  void aTokenGivesWhatItDeclaresOnce() {
    String token = jwtUtil.generateAccessToken(user("ADM", "ADM_SEC", "ADM", "ADM_SEC"), "jti");
    assertThat(jwtUtil.extractAuthorities(token))
        .extracting(SimpleGrantedAuthority::getAuthority)
        .containsExactly("ADM", "ADM_SEC");
    assertThat(jwtUtil.extractRoles(token)).containsExactly("ADM");
  }

  private int adminStatus(String role, String... authorities) throws Exception {
    String jti = UUID.randomUUID().toString();
    store(jti);
    return status(jwtUtil.generateAccessToken(user(role, authorities), jti));
  }

  private int status(String token) throws Exception {
    return send("GET", "/admin", null, "Authorization", "Bearer " + token).statusCode();
  }

  private void store(String jti) {
    OffsetDateTime now = OffsetDateTime.now();
    sessions.createSession(
        TestApp.USER_ID, jti, UUID.randomUUID().toString(), now, now.plusMinutes(1), "ACCESS");
  }

  private static BasicUserDetails user(String role, String... authorities) {
    return new BasicUserDetails(
        TestApp.USER_ID,
        "alice",
        "",
        true,
        false,
        List.of(new SimpleGrantedAuthority(role)),
        Arrays.stream(authorities).map(SimpleGrantedAuthority::new).toList());
  }
}
