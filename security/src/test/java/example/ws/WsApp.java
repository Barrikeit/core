package example.ws;

import dev.barrikeit.core.security.config.SecurityExceptionHandler;
import dev.barrikeit.core.security.config.SecurityProperties;
import dev.barrikeit.core.security.config.WebSocketSecurityConfiguration;
import dev.barrikeit.core.security.interceptor.AppHeaderValidatorInterceptor;
import dev.barrikeit.core.security.interceptor.JwtChannelInterceptor;
import java.security.Principal;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.persistence.autoconfigure.EntityScan;
import org.springframework.context.annotation.Configuration;
import org.springframework.data.jpa.repository.config.EnableJpaRepositories;
import org.springframework.messaging.handler.annotation.MessageMapping;
import org.springframework.messaging.handler.annotation.SendTo;
import org.springframework.messaging.simp.annotation.SendToUser;
import org.springframework.messaging.simp.config.ChannelRegistration;
import org.springframework.messaging.simp.config.MessageBrokerRegistry;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.stereotype.Controller;
import org.springframework.web.socket.config.annotation.EnableWebSocketMessageBroker;
import org.springframework.web.socket.config.annotation.StompEndpointRegistry;
import org.springframework.web.socket.config.annotation.WebSocketMessageBrokerConfigurer;

/**
 * A WebSocket application. Outside {@code dev.barrikeit}, so that the REST test application does not
 * scan it; it scans core's packages one by one for the same reason.
 */
@SpringBootApplication(
    scanBasePackages = {
      "example.ws",
      "dev.barrikeit.core.security.config",
      "dev.barrikeit.core.security.interceptor",
      "dev.barrikeit.core.security.service",
      "dev.barrikeit.core.security.util"
    })
@EntityScan("dev.barrikeit.core.security.data.entity")
@EnableJpaRepositories("dev.barrikeit.core.security.data.repository")
class WsApp {

  @Configuration
  @EnableWebSecurity
  static class Security extends WebSocketSecurityConfiguration {
    Security(SecurityProperties properties, SecurityExceptionHandler handler) {
      super(properties, handler);
    }

    @Override
    protected String apiPath() {
      return "";
    }
  }

  @Configuration
  @EnableWebSocketMessageBroker
  static class Broker implements WebSocketMessageBrokerConfigurer {
    private final AppHeaderValidatorInterceptor appHeader;
    private final JwtChannelInterceptor jwt;
    private final boolean byHand;

    Broker(
        AppHeaderValidatorInterceptor appHeader,
        JwtChannelInterceptor jwt,
        @Value("${test.interceptors-by-hand:false}") boolean byHand) {
      this.appHeader = appHeader;
      this.jwt = jwt;
      this.byHand = byHand;
    }

    @Override
    public void registerStompEndpoints(StompEndpointRegistry registry) {
      registry.addEndpoint("/ws").setAllowedOriginPatterns("*");
    }

    @Override
    public void configureMessageBroker(MessageBrokerRegistry registry) {
      registry.enableSimpleBroker("/topic", "/queue");
      registry.setApplicationDestinationPrefixes("/app");
    }

    /** As applications did before 2.1.0. */
    @Override
    public void configureClientInboundChannel(ChannelRegistration registration) {
      if (byHand) registration.interceptors(appHeader, jwt);
    }
  }

  @Controller
  static class Handlers {
    @MessageMapping("/news")
    @SendTo("/topic/news")
    String news(String text) {
      return text;
    }

    @MessageMapping("/me")
    @SendToUser(destinations = "/queue/answers", broadcast = false)
    String me(Principal principal) {
      return principal.getName();
    }

    @MessageMapping("/admin")
    @SendToUser(destinations = "/queue/answers", broadcast = false)
    @PreAuthorize("hasAuthority('ADM')")
    public String admin() {
      return "secret";
    }

    @MessageMapping("/security")
    @SendToUser(destinations = "/queue/answers", broadcast = false)
    @PreAuthorize("hasAuthority('ADM_SEC')")
    public String security() {
      return "fine-grained";
    }
  }
}
