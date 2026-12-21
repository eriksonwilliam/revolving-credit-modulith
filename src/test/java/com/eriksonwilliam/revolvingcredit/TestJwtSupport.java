package com.eriksonwilliam.revolvingcredit;

import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.math.BigInteger;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.NoSuchAlgorithmException;
import java.security.Signature;
import java.security.interfaces.RSAPublicKey;
import java.time.Instant;
import java.util.Arrays;
import java.util.Base64;
import java.util.concurrent.Executors;
import org.springframework.test.context.DynamicPropertyRegistry;

/**
 * Chaves RSA, JWKS local e tokens JWT gerados em memória por execução.
 * Nenhuma chave privada, pública de produção ou token é gravada no repositório.
 */
public final class TestJwtSupport {

    public static final String ISSUER = "http://issuer.test";

    private static final String KEY_ID = "test-key";
    private static final KeyPair KEYS = generate();
    private static final KeyPair OTHER_KEYS = generate();
    private static final String JWKS = jwksJson(KEYS.getPublic());
    private static final HttpServer SERVER = startServer();
    public static final String JWKS_URI = "http://127.0.0.1:" + SERVER.getAddress().getPort() + "/jwks";

    private TestJwtSupport() {
    }

    public static void register(DynamicPropertyRegistry registry) {
        registry.add("app.security.issuer-uri", () -> ISSUER);
        registry.add("app.security.jwk-set-uri", () -> JWKS_URI);
    }

    public static String token(String subject) {
        return token(subject, ISSUER, Instant.now().plusSeconds(300));
    }

    public static String token(String subject, String issuer, Instant expiresAt) {
        return mint("{\"iss\":\"" + issuer + "\",\"sub\":\"" + subject + "\",\"exp\":" + expiresAt.getEpochSecond() + "}");
    }

    public static String tokenWithoutSubject() {
        return mint("{\"iss\":\"" + ISSUER + "\",\"exp\":" + Instant.now().plusSeconds(300).getEpochSecond() + "}");
    }

    public static String tokenWithBlankSubject() {
        return token("   ");
    }

    public static String expiredToken(String subject) {
        return token(subject, ISSUER, Instant.now().minusSeconds(60));
    }

    public static String tokenWithWrongIssuer(String subject) {
        return token(subject, "http://outro-emissor.test", Instant.now().plusSeconds(300));
    }

    public static String tokenWithWrongSignature(String subject) {
        return mint("{\"iss\":\"" + ISSUER + "\",\"sub\":\"" + subject + "\",\"exp\":"
                + Instant.now().plusSeconds(300).getEpochSecond() + "}", OTHER_KEYS);
    }

    public static String malformedToken() {
        return "nao-e-um-jwt";
    }

    private static String mint(String payload) {
        return mint(payload, KEYS);
    }

    private static String mint(String payload, KeyPair keys) {
        var header = "{\"alg\":\"RS256\",\"typ\":\"JWT\",\"kid\":\"" + KEY_ID + "\"}";
        var signingInput = base64Url(header.getBytes(StandardCharsets.UTF_8)) + "."
                + base64Url(payload.getBytes(StandardCharsets.UTF_8));
        try {
            var signer = Signature.getInstance("SHA256withRSA");
            signer.initSign(keys.getPrivate());
            signer.update(signingInput.getBytes(StandardCharsets.US_ASCII));
            return signingInput + "." + base64Url(signer.sign());
        } catch (Exception e) {
            throw new IllegalStateException("falha ao assinar token de teste", e);
        }
    }

    private static KeyPair generate() {
        try {
            var generator = KeyPairGenerator.getInstance("RSA");
            generator.initialize(2048);
            return generator.generateKeyPair();
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("RSA indisponível", e);
        }
    }

    private static String jwksJson(java.security.PublicKey key) {
        var rsa = (RSAPublicKey) key;
        return "{\"keys\":[{\"kty\":\"RSA\",\"kid\":\"" + KEY_ID + "\",\"use\":\"sig\",\"alg\":\"RS256\",\"n\":\""
                + base64Url(unsignedBytes(rsa.getModulus())) + "\",\"e\":\""
                + base64Url(unsignedBytes(rsa.getPublicExponent())) + "\"}]}";
    }

    private static byte[] unsignedBytes(BigInteger value) {
        var bytes = value.toByteArray();
        return bytes.length > 1 && bytes[0] == 0 ? Arrays.copyOfRange(bytes, 1, bytes.length) : bytes;
    }

    private static String base64Url(byte[] bytes) {
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }

    private static HttpServer startServer() {
        try {
            var server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
            server.createContext("/jwks", exchange -> {
                var body = JWKS.getBytes(StandardCharsets.UTF_8);
                exchange.getResponseHeaders().add("Content-Type", "application/json");
                exchange.sendResponseHeaders(200, body.length);
                try (var out = exchange.getResponseBody()) {
                    out.write(body);
                }
            });
            server.setExecutor(Executors.newSingleThreadExecutor(runnable -> {
                var thread = new Thread(runnable, "test-jwks");
                thread.setDaemon(true);
                return thread;
            }));
            server.start();
            return server;
        } catch (IOException e) {
            throw new IllegalStateException("falha ao subir JWKS de teste", e);
        }
    }
}
