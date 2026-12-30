package com.mohit.aiagent.config;

import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.crypto.RSASSASigner;
import com.nimbusds.jose.jwk.JWKSet;
import com.nimbusds.jose.jwk.RSAKey;
import com.nimbusds.jose.jwk.gen.RSAKeyGenerator;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;
import com.sun.net.httpserver.HttpServer;
import java.net.InetSocketAddress;
import java.time.Instant;
import java.util.Date;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtException;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class JwtConfigTest {
    private static final String ISSUER = "https://auth.example.test";
    private static final String SUBJECT = "e5a8729d-f813-44d3-a4d5-6659a1995f5d";

    private HttpServer jwksServer;
    private RSAKey trustedKey;
    private JwtDecoder decoder;

    @BeforeEach
    void setUp() throws Exception {
        trustedKey = new RSAKeyGenerator(2048).keyID("incident-test-key").generate();
        jwksServer = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        jwksServer.createContext("/jwks", exchange -> {
            byte[] body = new JWKSet(trustedKey.toPublicJWK()).toString().getBytes();
            exchange.getResponseHeaders().set("Content-Type", "application/json");
            exchange.sendResponseHeaders(200, body.length);
            try (var output = exchange.getResponseBody()) {
                output.write(body);
            }
        });
        jwksServer.start();
        String jwksUri = "http://127.0.0.1:" + jwksServer.getAddress().getPort() + "/jwks";
        decoder = new JwtConfig().jwtDecoder(jwksUri, ISSUER, "INCIDENT_AGENT,incident-agent-web");
    }

    @AfterEach
    void tearDown() {
        jwksServer.stop(0);
    }

    @Test
    void acceptsAValidCentralAuthRs256Token() throws Exception {
        var jwt = decoder.decode(token(trustedKey, ISSUER, List.of("INCIDENT_AGENT"),
                "INCIDENT_AGENT", List.of("INCIDENT_USER"), SUBJECT, Instant.now().plusSeconds(300)));
        assertEquals(SUBJECT, jwt.getSubject());
        assertEquals("INCIDENT_AGENT", jwt.getClaimAsString("application"));
    }

    @Test
    void rejectsInvalidSignatureIssuerAudienceApplicationRoleSubjectAndExpiry() throws Exception {
        RSAKey attackerKey = new RSAKeyGenerator(2048).keyID(trustedKey.getKeyID()).generate();
        assertInvalid(token(attackerKey, ISSUER, List.of("INCIDENT_AGENT"),
                "INCIDENT_AGENT", List.of("INCIDENT_USER"), SUBJECT, Instant.now().plusSeconds(300)));
        assertInvalid(token(trustedKey, "https://wrong.example", List.of("INCIDENT_AGENT"),
                "INCIDENT_AGENT", List.of("INCIDENT_USER"), SUBJECT, Instant.now().plusSeconds(300)));
        assertInvalid(token(trustedKey, ISSUER, List.of("LEVELUP"),
                "INCIDENT_AGENT", List.of("INCIDENT_USER"), SUBJECT, Instant.now().plusSeconds(300)));
        assertInvalid(token(trustedKey, ISSUER, List.of("INCIDENT_AGENT", "OTHER"),
                "INCIDENT_AGENT", List.of("INCIDENT_USER"), SUBJECT, Instant.now().plusSeconds(300)));
        assertInvalid(token(trustedKey, ISSUER, List.of("INCIDENT_AGENT"),
                "LEVELUP", List.of("INCIDENT_USER"), SUBJECT, Instant.now().plusSeconds(300)));
        assertInvalid(token(trustedKey, ISSUER, List.of("INCIDENT_AGENT"),
                "INCIDENT_AGENT", List.of("PORTFOLIO_ADMIN"), SUBJECT, Instant.now().plusSeconds(300)));
        assertInvalid(token(trustedKey, ISSUER, List.of("INCIDENT_AGENT"),
                "INCIDENT_AGENT", List.of("INCIDENT_USER"), "not-a-uuid", Instant.now().plusSeconds(300)));
        assertInvalid(token(trustedKey, ISSUER, List.of("INCIDENT_AGENT"),
                "INCIDENT_AGENT", List.of("INCIDENT_USER"), SUBJECT, Instant.now().minusSeconds(120)));
    }

    private void assertInvalid(String token) {
        assertThrows(JwtException.class, () -> decoder.decode(token));
    }

    private static String token(RSAKey signingKey, String issuer, List<String> audiences,
                                String application, List<String> roles, String subject, Instant expiresAt)
            throws Exception {
        Instant now = Instant.now();
        JWTClaimsSet claims = new JWTClaimsSet.Builder()
                .issuer(issuer)
                .subject(subject)
                .audience(audiences)
                .issueTime(Date.from(now))
                .expirationTime(Date.from(expiresAt))
                .jwtID(UUID.randomUUID().toString())
                .claim("application", application)
                .claim("roles", roles)
                .build();
        SignedJWT jwt = new SignedJWT(new JWSHeader.Builder(JWSAlgorithm.RS256)
                .keyID(signingKey.getKeyID()).build(), claims);
        jwt.sign(new RSASSASigner(signingKey.toPrivateKey()));
        return jwt.serialize();
    }
}
