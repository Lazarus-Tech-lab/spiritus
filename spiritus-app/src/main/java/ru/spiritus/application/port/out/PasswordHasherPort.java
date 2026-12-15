package ru.spiritus.application.port.out;

/** BCrypt-хеш паролей (порт для AuthService). */
public interface PasswordHasherPort {
    String hash(String rawPassword);
    boolean matches(String rawPassword, String passwordHash);
}
