package ru.spiritus.infrastructure.security;

import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;
import ru.spiritus.application.port.out.PasswordHasherPort;

@Component
public class BcryptPasswordHasher implements PasswordHasherPort {
    private final PasswordEncoder encoder = new BCryptPasswordEncoder();

    @Override public String hash(String rawPassword) { return encoder.encode(rawPassword); }
    @Override public boolean matches(String rawPassword, String passwordHash) {
        return rawPassword != null && passwordHash != null && encoder.matches(rawPassword, passwordHash);
    }
}
