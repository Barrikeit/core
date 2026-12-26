package example.ws;

import static org.assertj.core.api.Assertions.assertThat;

import dev.barrikeit.core.security.interceptor.JwtChannelInterceptor;
import dev.barrikeit.core.security.interceptor.StompDestinationInterceptor;
import org.junit.jupiter.api.Test;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.messaging.support.AbstractMessageChannel;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;

class WiringTest {

  @Test
  void anApplicationDoesNotHaveToRegisterAnything() {
    assertIsSecured(WsApp.class);
  }

  @Test
  void anApplicationMayEnableMethodSecurityItself() {
    assertIsSecured(WsApp.class, OwnMethodSecurity.class);
  }

  private static void assertIsSecured(Class<?>... sources) {
    try (var context =
        new SpringApplicationBuilder(sources)
            .run("--server.port=0", "--spring.datasource.url=jdbc:h2:mem:wiring")) {
      var channel = context.getBean("clientInboundChannel", AbstractMessageChannel.class);
      assertThat(channel.getInterceptors())
          .hasAtLeastOneElementOfType(JwtChannelInterceptor.class)
          .hasAtLeastOneElementOfType(StompDestinationInterceptor.class);
      assertThat(context.containsBean("preAuthorizeAuthorizationMethodInterceptor")).isTrue();
    }
  }

  @EnableMethodSecurity
  static class OwnMethodSecurity {}
}
