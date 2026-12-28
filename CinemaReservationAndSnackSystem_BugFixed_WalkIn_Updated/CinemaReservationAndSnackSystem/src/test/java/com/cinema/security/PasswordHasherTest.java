package com.cinema.security;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class PasswordHasherTest {
    @Test void hashesAndVerifiesCorrectPassword() throws Exception {
        String hash = PasswordHasher.hashPassword("CinemaPass123!");
        assertTrue(PasswordHasher.verifyPassword("CinemaPass123!", hash));
        assertFalse(PasswordHasher.verifyPassword("WrongPassword", hash));
    }
}
