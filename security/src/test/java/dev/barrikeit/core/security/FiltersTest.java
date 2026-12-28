package dev.barrikeit.core.security;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import dev.barrikeit.core.security.config.SecurityProperties;
import dev.barrikeit.core.security.filter.AppHeaderValidatorFilter;
import dev.barrikeit.core.security.filter.RateLimitingFilter;
import dev.barrikeit.core.security.interceptor.AppHeaderValidatorInterceptor;
import dev.barrikeit.core.security.interceptor.JwtChannelInterceptor;
import dev.barrikeit.core.security.service.UserSessionService;
import dev.barrikeit.core.security.util.JwtUtil;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.messaging.Message;
import org.springframework.messaging.MessagingException;
import org.springframework.messaging.simp.stomp.StompCommand;
import org.springframework.messaging.simp.stomp.StompHeaderAccessor;
import org.springframework.messaging.support.MessageBuilder;
import org.springframework.mock.web.MockFilterChain;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.util.ReflectionTestUtils;

class FiltersTest {

  // --- rate limit behind a proxy ---

  private final RateLimitingFilter limiter =
      new RateLimitingFilter(true, 1, 1, 1, List.of("/auth/login"), List.of("10.0.0.0/8"));

  @Test
  void clientsBehindATrustedProxyHaveTheirOwnAllowance() throws Exception {
    assertThat(login("10.0.0.1", "1.1.1.1")).isEqualTo(200);
    assertThat(login("10.0.0.1", "2.2.2.2")).isEqualTo(200);
    assertThat(login("10.0.0.1", "1.1.1.1")).isEqualTo(429);
  }

  @ParameterizedTest
  @ValueSource(strings = {"9.9.9.9, 1.1.1.1", "9.9.9.9, 1.1.1.1, 10.0.0.2", "made-up, 1.1.1.1"})
  void whatTheClientPutInTheHeaderIsIgnored(String forwarded) throws Exception {
    assertThat(login("10.0.0.1", "1.1.1.1")).isEqualTo(200);
    assertThat(login("10.0.0.1", forwarded)).isEqualTo(429);
  }

  @Test
  void theHeaderOfAnUntrustedAddressIsIgnored() throws Exception {
    assertThat(login("3.3.3.3", "1.1.1.1")).isEqualTo(200);
    assertThat(login("3.3.3.3", "2.2.2.2")).isEqualTo(429);
  }

  @Test
  void aHeaderThatIsNotAnAddressFallsBackToTheProxy() throws Exception {
    assertThat(login("10.0.0.1", "one.example")).isEqualTo(200);
    assertThat(login("10.0.0.1", "two.example")).isEqualTo(429);
  }

  // --- one allowance for each customer ---

  @ParameterizedTest
  @CsvSource({
    "2001:db8:1:2::1, 2001:db8:1:2:ffff:ffff:ffff:ffff, 429",
    "2001:db8:1:2::1, 2001:0DB8:0001:0002:0:0:0:9, 429",
    "2001:db8:1:2::1, 2001:db8:1:3::1, 200",
    "2001:db8::1, 2001:db8:0:0:1::1, 429",
    "fe80::1%eth0, fe80::2%eth0, 429",
    "::ffff:1.1.1.1, 1.1.1.1, 429",
    "::ffff:101:101, 1.1.1.1, 429",
    "::ffff:1.1.1.1, ::ffff:1.1.1.2, 200",
    "1.1.1.1, 1.1.1.2, 200"
  })
  void anIpv6NetworkSharesOneAllowance(String first, String second, int status) throws Exception {
    var direct = new RateLimitingFilter(true, 1, 1, 1, List.of("/auth/login"));
    assertThat(login(direct, first, null)).isEqualTo(200);
    assertThat(login(direct, second, null)).isEqualTo(status);
    if (first.contains("%")) return; // a proxy does not send those
    assertThat(login("10.0.0.1", first)).isEqualTo(200);
    assertThat(login("10.0.0.1", second)).isEqualTo(status);
  }

  @Test
  void theAddressesOfANetworkDoNotAccumulate() throws Exception {
    for (int i = 1; i <= 20; i++) login("10.0.0.1", "2001:db8::" + i);
    assertThat((Map<?, ?>) ReflectionTestUtils.getField(limiter, "buckets")).hasSize(1);
  }

  @ParameterizedTest
  @ValueSource(strings = {"1:2", "::::", ".:1", "1.1.1.1:80", "fffff::1"})
  void whatIsAlmostAnAddressIsNotAnError(String forwarded) throws Exception {
    assertThat(login("10.0.0.1", forwarded)).isEqualTo(200);
    assertThat(login("10.0.0.1", forwarded)).isEqualTo(429);
  }

  @Test
  void aNeighbourOfATrustedProxyIsNotTrusted() throws Exception {
    var filter =
        new RateLimitingFilter(
            true, 1, 1, 1, List.of("/auth/login"), List.of("2001:db8::1"));
    assertThat(login(filter, "2001:db8::1", "1.1.1.1")).isEqualTo(200);
    assertThat(login(filter, "2001:db8::1", "2.2.2.2")).isEqualTo(200);
    assertThat(login(filter, "2001:db8::2", "3.3.3.3")).isEqualTo(200);
    assertThat(login(filter, "2001:db8::2", "4.4.4.4")).isEqualTo(429);
  }

  private int login(String remote, String forwarded) throws Exception {
    return login(limiter, remote, forwarded);
  }

  private static int login(RateLimitingFilter limiter, String remote, String forwarded)
      throws Exception {
    MockHttpServletRequest request = new MockHttpServletRequest("POST", "/api/v1/auth/login");
    request.setRemoteAddr(remote);
    if (forwarded != null) request.addHeader("X-Forwarded-For", forwarded);
    MockHttpServletResponse response = new MockHttpServletResponse();
    limiter.doFilter(request, response, new MockFilterChain());
    return response.getStatus();
  }

  // --- app header ---

  @ParameterizedTest
  @CsvSource({
    "/, 400", "/x, 400", "/api, 400", "/api/v1, 400", "/api/v1/users, 400",
    "/api/v1/version, 200", "/api/v1/%76ersion, 200", "/error, 200"
  })
  void everyAddressIsCheckedHoweverShort(String path, int status) throws Exception {
    var config = new SecurityProperties.AppValidatorFilterProperties();
    config.setAppHeaderNameValidationFilter(true);
    config.setAppHeaderName("app");
    config.setAppSelfName("me");
    MockHttpServletRequest request = new MockHttpServletRequest("GET", "/ctx" + path);
    request.setContextPath("/ctx");
    MockHttpServletResponse response = new MockHttpServletResponse();
    new AppHeaderValidatorFilter("/api/v1", config)
        .doFilter(request, response, new MockFilterChain());
    assertThat(response.getStatus()).isEqualTo(status);
  }

  // --- websocket login ---

  /** Spring treats STOMP like CONNECT. */
  @ParameterizedTest
  @EnumSource(
      value = StompCommand.class,
      names = {"CONNECT", "STOMP"})
  void bothConnectFramesAreChecked(StompCommand command) {
    var app = new SecurityProperties.AppValidatorFilterProperties();
    app.setAppHeaderNameValidationFilter(true);
    app.setAppHeaderName("app");
    app.setAppSelfName("me");
    SecurityProperties properties = new SecurityProperties();
    properties.setAppValidatorFilter(app);
    StompHeaderAccessor accessor = StompHeaderAccessor.create(command);
    accessor.setLeaveMutable(true);
    Message<byte[]> frame =
        MessageBuilder.createMessage(new byte[0], accessor.getMessageHeaders());

    var login = new JwtChannelInterceptor(mock(JwtUtil.class), mock(UserSessionService.class));
    assertThatThrownBy(() -> login.preSend(frame, null)).isInstanceOf(MessagingException.class);
    var header = new AppHeaderValidatorInterceptor(properties);
    assertThatThrownBy(() -> header.preSend(frame, null)).isInstanceOf(MessagingException.class);
  }

  @Test
  void aWebSocketOnlyOpensWithAnAccessToken() {
    SecurityProperties properties = new SecurityProperties();
    var jwt = new SecurityProperties.JwtProperties();
    jwt.setIssuer("test");
    jwt.setSecret("secret");
    jwt.setExpiration(60);
    jwt.setExpirationRefresh(60);
    properties.setJwt(jwt);
    JwtUtil jwtUtil = new JwtUtil(properties);
    UserSessionService sessions = mock(UserSessionService.class);
    when(sessions.validateToken(any(), any())).thenReturn(true);
    JwtChannelInterceptor interceptor = new JwtChannelInterceptor(jwtUtil, sessions);

    String access = jwtUtil.generateAccessToken(TestApp.user(false), "a");
    String refresh = jwtUtil.generateRefreshToken(TestApp.user(false), "r");
    assertThat(interceptor.preSend(connect(access), null)).isNotNull();
    for (String token : List.of(refresh, "nonsense")) {
      assertThatThrownBy(() -> interceptor.preSend(connect(token), null))
          .isInstanceOf(MessagingException.class);
    }
  }

  private static Message<byte[]> connect(String token) {
    StompHeaderAccessor accessor = StompHeaderAccessor.create(StompCommand.CONNECT);
    accessor.setLeaveMutable(true);
    accessor.addNativeHeader("Authorization", "Bearer " + token);
    return MessageBuilder.createMessage(new byte[0], accessor.getMessageHeaders());
  }
}
