package dev.barrikeit.core.security.config;

import dev.barrikeit.core.security.interceptor.AppHeaderValidatorInterceptor;
import dev.barrikeit.core.security.interceptor.CorrelationIdInterceptor;
import dev.barrikeit.core.security.interceptor.JwtChannelInterceptor;
import dev.barrikeit.core.security.interceptor.SocketMonitor;
import dev.barrikeit.core.security.interceptor.StompDestinationInterceptor;
import dev.barrikeit.core.security.interceptor.StompErrorHandler;
import dev.barrikeit.core.security.service.UserSessionService;
import java.util.ArrayList;
import java.util.List;
import org.springframework.beans.factory.BeanFactory;
import org.springframework.beans.factory.SmartInitializingSingleton;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnClass;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.messaging.simp.SimpMessagingTemplate;
import org.springframework.messaging.support.AbstractMessageChannel;
import org.springframework.messaging.support.ChannelInterceptor;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.security.messaging.context.SecurityContextChannelInterceptor;
import org.springframework.util.ClassUtils;
import org.springframework.web.socket.config.annotation.StompEndpointRegistry;
import org.springframework.web.socket.config.annotation.WebSocketMessageBrokerConfigurationSupport;
import org.springframework.web.socket.config.annotation.WebSocketMessageBrokerConfigurer;
import org.springframework.web.socket.config.annotation.WebSocketTransportRegistration;

/**
 * Secures every application that uses the STOMP broker ({@code @EnableWebSocketMessageBroker}),
 * without any code of its own:
 *
 * <ul>
 *   <li>Checks each client frame: application header, access token and destination.
 *   <li>Makes {@code @PreAuthorize} work on {@code @MessageMapping} methods.
 *   <li>Closes sockets when their login ends ({@link SocketMonitor}).
 *   <li>Answers rejected frames with a code ({@link StompErrorHandler}).
 *   <li>Gives the log lines of each frame an id in common ({@link CorrelationIdInterceptor}).
 * </ul>
 *
 * <p>{@code @EnableWebSocketSecurity} is not used because it demands a CSRF token, which a stateless
 * application does not have.
 */
@AutoConfiguration(after = SecurityAutoConfiguration.class)
@ConditionalOnClass(WebSocketMessageBrokerConfigurationSupport.class)
@ConditionalOnBean(WebSocketMessageBrokerConfigurationSupport.class)
@ConditionalOnProperty(name = "security.enabled", havingValue = "true", matchIfMissing = true)
public class WebSocketSecurityAutoConfiguration {

  private static final String SECURITY_MESSAGING_CLASS =
      "org.springframework.security.messaging.context.SecurityContextChannelInterceptor";

  @Bean
  SocketMonitor socketMonitor(
      UserSessionService userSessionService,
      SecurityProperties securityProperties,
      BeanFactory beans) {
    return new SocketMonitor(
        userSessionService,
        () -> beans.getBean("brokerMessagingTemplate", SimpMessagingTemplate.class),
        securityProperties.getWebsocket().getSessionCheckInterval());
  }

  /** Runs before the application's own, which can therefore replace the error handler. */
  @Bean
  @Order(Ordered.HIGHEST_PRECEDENCE)
  WebSocketMessageBrokerConfigurer securityWebSocketConfigurer(SocketMonitor socketMonitor) {
    return new WebSocketMessageBrokerConfigurer() {
      @Override
      public void registerStompEndpoints(StompEndpointRegistry registry) {
        registry.setErrorHandler(new StompErrorHandler());
      }

      @Override
      public void configureWebSocketTransport(WebSocketTransportRegistration registration) {
        registration.addDecoratorFactory(socketMonitor);
      }
    };
  }

  /**
   * Puts the checks before any interceptor of the application. Done on the finished channel, and not
   * in the configurer, to drop those that the application still registers by hand: they would run
   * twice.
   */
  @Bean
  SmartInitializingSingleton clientInboundChannelSecurity(
      @Qualifier("clientInboundChannel") AbstractMessageChannel channel,
      AppHeaderValidatorInterceptor appHeaderInterceptor,
      JwtChannelInterceptor jwtInterceptor,
      SecurityProperties securityProperties) {
    if (!ClassUtils.isPresent(SECURITY_MESSAGING_CLASS, getClass().getClassLoader())) {
      throw new IllegalStateException(
          "An application with a STOMP broker needs the dependency"
              + " org.springframework.security:spring-security-messaging");
    }
    return () -> {
      List<ChannelInterceptor> interceptors = new ArrayList<>();
      interceptors.add(new CorrelationIdInterceptor()); // first: the checks also write in the log
      interceptors.add(appHeaderInterceptor);
      interceptors.add(jwtInterceptor);
      interceptors.add(new StompDestinationInterceptor(securityProperties));
      interceptors.add(new SecurityContextChannelInterceptor());
      channel.getInterceptors().stream()
          .filter(own -> own != appHeaderInterceptor && own != jwtInterceptor)
          .filter(own -> own.getClass() != AppHeaderValidatorInterceptor.class)
          .filter(own -> own.getClass() != JwtChannelInterceptor.class)
          .forEach(interceptors::add);
      channel.setInterceptors(interceptors);
    };
  }

  /**
   * For applications that forgot {@code @EnableMethodSecurity}: their {@code @PreAuthorize} would be
   * ignored. Not a {@code @Configuration}, so that component scans do not pick it up without the
   * conditions above.
   */
  @EnableMethodSecurity
  @ConditionalOnMissingBean(name = "preAuthorizeAuthorizationMethodInterceptor")
  static class MethodSecurity {}
}
