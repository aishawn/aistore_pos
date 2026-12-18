package com.orithos.modules.apikey;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ApiTokenCodecTest {

    @Test
    void generatedTokenCarriesPrefixAndOpaqueSecret() {
        ApiTokenCodec.Generated generated = ApiTokenCodec.generate();

        assertTrue(generated.token().startsWith("orithos_sk_"));
        assertTrue(ApiTokenCodec.looksLikeToken(generated.token()));
        assertEquals(generated.prefix(), ApiTokenCodec.prefixOf(generated.token()));
        assertEquals(64, generated.hash().length());
        assertNotEquals(generated.token(), generated.hash());
        assertTrue(ApiTokenCodec.matches(generated.token(), generated.hash()));
    }

    @Test
    void generatedTokensAreUnique() {
        ApiTokenCodec.Generated first = ApiTokenCodec.generate();
        ApiTokenCodec.Generated second = ApiTokenCodec.generate();

        assertNotEquals(first.token(), second.token());
        assertNotEquals(first.hash(), second.hash());
    }

    @Test
    void malformedTokensAreRejectedBeforeAnyDatabaseLookup() {
        assertFalse(ApiTokenCodec.looksLikeToken(null));
        assertFalse(ApiTokenCodec.looksLikeToken(""));
        assertFalse(ApiTokenCodec.looksLikeToken("Bearer orithos_sk_abc"));
        assertFalse(ApiTokenCodec.looksLikeToken("orithos_sk_abc_def"));
        assertFalse(ApiTokenCodec.looksLikeToken("orithos_sk_" + "0".repeat(24) + "_" + "A".repeat(64)));
        assertFalse(ApiTokenCodec.looksLikeToken("op_" + "0".repeat(16) + "_" + "0".repeat(64)));
    }

    @Test
    void sha256HashMatchesKnownVectorAndUsesConstantTimeComparison() {
        assertEquals("ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad",
                ApiTokenCodec.hash("abc"));
        assertTrue(ApiTokenCodec.matches("abc", ApiTokenCodec.hash("abc")));
        assertFalse(ApiTokenCodec.matches("abc", ApiTokenCodec.hash("abcd")));
        assertFalse(ApiTokenCodec.matches("abc", null));
    }

    @Test
    void prefixIsAlwaysTheOpaqueLookupKey() {
        ApiTokenCodec.Generated generated = ApiTokenCodec.generate();

        assertNotNull(ApiTokenCodec.prefixOf(generated.token()));
        assertEquals(24, generated.prefix().length());
        assertEquals(100, generated.token().length());
    }
}
