package example.other;

import org.springframework.stereotype.Service;

/** A service outside the packages that {@code LoggingAspectTest} chooses. */
@Service
public class OtherService {
  public String greet() {
    return "hello";
  }
}
