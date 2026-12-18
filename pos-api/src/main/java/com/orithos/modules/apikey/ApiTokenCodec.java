package com.orithos.modules.apikey;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.util.HexFormat;
import java.util.regex.Pattern;

/** Generates and verifies high-entropy store API tokens. */
public final class ApiTokenCodec {

    public static final String LITERAL_PREFIX = "orithos_sk_";
    private static final int PREFIX_HEX_LENGTH = 24;
    private static final int SECRET_HEX_LENGTH = 64;
    private static final Pattern HEX = Pattern.compile("^[0-9a-f]+$");
    private static final SecureRandom RANDOM = new SecureRandom();
    private static final HexFormat HEX_FORMAT = HexFormat.of();

    public record Generated(String token, String prefix, String hash) {
    }

    private ApiTokenCodec() {
    }

    public static Generated generate() {
        String prefix = randomHex(12);
        String secret = randomHex(32);
        String token = LITERAL_PREFIX + prefix + "_" + secret;
        return new Generated(token, prefix, hash(token));
    }

    public static boolean looksLikeToken(String token) {
        if (token == null || !token.startsWith(LITERAL_PREFIX)) {
            return false;
        }
        int separator = token.indexOf('_', LITERAL_PREFIX.length());
        if (separator < 0) {
            return false;
        }
        String prefix = token.substring(LITERAL_PREFIX.length(), separator);
        String secret = token.substring(separator + 1);
        return isHex(prefix, PREFIX_HEX_LENGTH) && isHex(secret, SECRET_HEX_LENGTH);
    }

    public static String prefixOf(String token) {
        if (!looksLikeToken(token)) {
            return null;
        }
        int separator = token.indexOf('_', LITERAL_PREFIX.length());
        return token.substring(LITERAL_PREFIX.length(), separator);
    }

    public static String hash(String token) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            return HEX_FORMAT.formatHex(digest.digest(token.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 is not available", e);
        }
    }

    /** Constant-time comparison of the SHA-256 hash. */
    public static boolean matches(String token, String storedHash) {
        if (token == null || storedHash == null) {
            return false;
        }
        byte[] actual = hash(token).getBytes(StandardCharsets.US_ASCII);
        byte[] expected = storedHash.getBytes(StandardCharsets.US_ASCII);
        return MessageDigest.isEqual(actual, expected);
    }

    private static String randomHex(int bytes) {
        byte[] buffer = new byte[bytes];
        RANDOM.nextBytes(buffer);
        return HEX_FORMAT.formatHex(buffer);
    }

    private static boolean isHex(String value, int length) {
        return value != null && value.length() == length && HEX.matcher(value).matches();
    }
}
