package dev.barrikeit.core.security.rest.dto;

import dev.barrikeit.core.validation.Alphanumeric;
import dev.barrikeit.core.validation.Sanitize;
import jakarta.validation.constraints.NotBlank;
import lombok.AllArgsConstructor;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

@Getter
@Setter
@AllArgsConstructor
@NoArgsConstructor
public class LoginDto {
  @Alphanumeric @NotBlank @Sanitize private String username;

  /** Only compared with the stored one, so whatever registration accepted must get through. */
  @NotBlank private String password;
}
