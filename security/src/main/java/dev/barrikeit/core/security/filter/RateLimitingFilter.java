package dev.barrikeit.core.security.filter;

import io.github.bucket4j.Bandwidth;
import io.github.bucket4j.Bucket;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.net.InetAddress;
import java.net.UnknownHostException;
import java.time.Duration;
import java.util.Arrays;
import java.util.Collections;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;
import java.util.regex.Pattern;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.security.web.util.matcher.IpAddressMatcher;
import org.springframework.web.filter.OncePerRequestFilter;
import org.springframework.web.util.UrlPathHelper;

/**
 * Per-IP rate limiter applied to authentication endpoints.
 *
 * <p>Uses Bucket4j token-bucket algorithm. Each client IP gets its own bucket. When the bucket
 * runs dry the filter short-circuits with HTTP 429 and does not continue the filter chain.
 *
 * <p>The list of rate-limited URI suffixes and the bucket parameters are injected at construction
 * time so child projects can configure them from {@code SecurityProperties.RateLimitProperties}.
 *
 * <p>Suffixes are compared with the decoded path, the one the controllers are matched against.
 *
 * <p>The client is the address the connection comes from. {@code X-Forwarded-For} is written by
 * the client, so it is only read when the connection comes from one of the trusted proxies.
 *
 * <p>All the IPv6 addresses with the same first 64 bits share one bucket: that is the least that a
 * single customer gets, and they could use a new one for each request.
 */
@Slf4j
public class RateLimitingFilter extends OncePerRequestFilter {

  /** Only what can be an address: anything else could be looked up as a host name. */
  private static final Pattern IP_ADDRESS =
      Pattern.compile("\\d{1,3}(\\.\\d{1,3}){3}|[0-9a-fA-F:.]*:[0-9a-fA-F:.]*");

  private final boolean enabled;
  private final int capacity;
  private final int refillTokens;
  private final int refillPeriodMinutes;
  private final List<String> rateLimitedSuffixes;
  private final List<IpAddressMatcher> trustedProxies;
  private final Map<String, Bucket> buckets = new ConcurrentHashMap<>();
  private final AtomicLong nextCleanup = new AtomicLong(System.nanoTime());
  private final AtomicBoolean proxyWarned = new AtomicBoolean();

  public RateLimitingFilter(
      boolean enabled,
      int capacity,
      int refillTokens,
      int refillPeriodMinutes,
      List<String> rateLimitedSuffixes) {
    this(
        enabled, capacity, refillTokens, refillPeriodMinutes, rateLimitedSuffixes, List.of());
  }

  /**
   * @param trustedProxies addresses or CIDR ranges of the reverse proxies in front of the
   *     application, whose {@code X-Forwarded-For} header is believed
   */
  public RateLimitingFilter(
      boolean enabled,
      int capacity,
      int refillTokens,
      int refillPeriodMinutes,
      List<String> rateLimitedSuffixes,
      List<String> trustedProxies) {
    this.enabled = enabled;
    this.capacity = capacity;
    this.refillTokens = refillTokens;
    this.refillPeriodMinutes = refillPeriodMinutes;
    this.rateLimitedSuffixes = rateLimitedSuffixes;
    this.trustedProxies = trustedProxies.stream().map(IpAddressMatcher::new).toList();
  }

  @Override
  protected void doFilterInternal(
      HttpServletRequest request, HttpServletResponse response, FilterChain chain)
      throws ServletException, IOException {

    if (!enabled || !isRateLimited(request)) {
      chain.doFilter(request, response);
      return;
    }

    forgetIdleClients();
    String ip = resolveClientIp(request);
    Bucket bucket = buckets.computeIfAbsent(bucketKey(ip), key -> newBucket());

    if (bucket.tryConsume(1)) {
      chain.doFilter(request, response);
    } else {
      log.warn("Rate limit exceeded for IP={}", ip);
      response.setStatus(HttpStatus.TOO_MANY_REQUESTS.value());
      response.setContentType(MediaType.APPLICATION_JSON_VALUE);
      response
          .getWriter()
          .write("{\"status\":429,\"error\":\"Too Many Requests\",\"message\":\"Rate limit exceeded\"}");
    }
  }

  private boolean isRateLimited(HttpServletRequest request) {
    String path = UrlPathHelper.defaultInstance.getPathWithinApplication(request);
    return rateLimitedSuffixes.stream().anyMatch(path::endsWith);
  }

  /** A full bucket is the same as a new one, so without this every address ever seen stays. */
  private void forgetIdleClients() {
    long now = System.nanoTime();
    long due = nextCleanup.get();
    if (now - due >= 0
        && nextCleanup.compareAndSet(due, now + Duration.ofMinutes(refillPeriodMinutes).toNanos())) {
      buckets.values().removeIf(bucket -> bucket.getAvailableTokens() >= capacity);
    }
  }

  private Bucket newBucket() {
    return Bucket.builder()
        .addLimit(
            Bandwidth.builder()
                .capacity(capacity)
                .refillGreedy(refillTokens, Duration.ofMinutes(refillPeriodMinutes))
                .build())
        .build();
  }

  /** The /64 of an IPv6 address. IPv4 addresses, also when written as IPv6, are used whole. */
  private static String bucketKey(String ip) {
    int scope = ip.indexOf('%'); // fe80::1%eth0
    String address = scope < 0 ? ip : ip.substring(0, scope);
    // Whatever passes this is parsed or refused by Java, but never looked up as a host name
    if (!address.contains(":")
        || !IP_ADDRESS.matcher(address).matches()
        || address.startsWith(".")) {
      return ip;
    }
    try {
      InetAddress parsed = InetAddress.getByName(address);
      byte[] bytes = parsed.getAddress();
      return bytes.length == 4 // it was ::ffff:1.2.3.4
          ? parsed.getHostAddress()
          : HexFormat.of().formatHex(bytes, 0, 8) + "/64";
    } catch (UnknownHostException e) {
      return ip;
    }
  }

  private String resolveClientIp(HttpServletRequest request) {
    String client = request.getRemoteAddr();
    if (!isTrustedProxy(client)) {
      if (request.getHeader("X-Forwarded-For") != null && proxyWarned.compareAndSet(false, true)) {
        log.warn(
            "Ignoring X-Forwarded-For from {}. If that is your reverse proxy, add it to"
                + " security.rate-limit.trusted-proxies: until then its clients share one allowance",
            client);
      }
      return client;
    }
    // Each proxy appends the address it saw, so walk back from the nearest one and stop at the
    // first address that is not a proxy: everything before it was written by the client.
    List<String> hops =
        Collections.list(request.getHeaders("X-Forwarded-For")).stream()
            .flatMap(header -> Arrays.stream(header.split(",")))
            .map(String::trim)
            .toList();
    for (int i = hops.size() - 1; i >= 0 && isTrustedProxy(client); i--) {
      if (!IP_ADDRESS.matcher(hops.get(i)).matches()) {
        break;
      }
      client = hops.get(i);
    }
    return client;
  }

  private boolean isTrustedProxy(String address) {
    return trustedProxies.stream().anyMatch(proxy -> proxy.matches(address));
  }
}
