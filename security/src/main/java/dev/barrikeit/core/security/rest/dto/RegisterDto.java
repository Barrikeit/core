package dev.barrikeit.core.security.rest.dto;

import dev.barrikeit.core.validation.Alphanumeric;
import dev.barrikeit.core.validation.Password;
import dev.barrikeit.core.validation.Sanitize;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import lombok.AllArgsConstructor;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

@Getter
@Setter
@AllArgsConstructor
@NoArgsConstructor
public class RegisterDto {
  @Alphanumeric @NotBlank @Sanitize private String username;
  @Email @NotBlank private String email;
  @Password @NotBlank private String password;
}
