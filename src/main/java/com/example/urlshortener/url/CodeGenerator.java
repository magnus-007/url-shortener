package com.example.urlshortener.url;

import java.security.SecureRandom;

import com.example.urlshortener.config.AppProperties;
import org.springframework.stereotype.Component;

/**
 * Generates random base62 codes. With 7 characters there are 62^7 (about 3.5 trillion)
 * possible codes, so collisions are rare; the service still checks and retries, and the
 * unique constraint in Postgres is the final guarantee.
 *
 * <p>Random codes (rather than base62 of the row id) are not guessable or enumerable,
 * and they share one namespace with custom aliases without special cases.
 */
@Component
public class CodeGenerator {

    static final String ALPHABET = "0123456789ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz";

    private final SecureRandom random = new SecureRandom();
    private final int length;

    public CodeGenerator(AppProperties properties) {
        if (properties.codeLength() < 4 || properties.codeLength() > 16) {
            throw new IllegalArgumentException("app.code-length must be between 4 and 16");
        }
        this.length = properties.codeLength();
    }

    public String next() {
        char[] chars = new char[length];
        for (int i = 0; i < length; i++) {
            chars[i] = ALPHABET.charAt(random.nextInt(ALPHABET.length()));
        }
        return new String(chars);
    }
}
