package com.mohit.aiagent.config;

import java.util.Arrays;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.oauth2.core.DelegatingOAuth2TokenValidator;
import org.springframework.security.oauth2.core.OAuth2Error;
import org.springframework.security.oauth2.core.OAuth2TokenValidator;
import org.springframework.security.oauth2.core.OAuth2TokenValidatorResult;
import org.springframework.security.oauth2.jose.jws.SignatureAlgorithm;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtIssuerValidator;
import org.springframework.security.oauth2.jwt.JwtTimestampValidator;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;

@Configuration
public class JwtConfig {
    private static final String APPLICATION = "INCIDENT_AGENT";
    private static final Set<String> INCIDENT_ROLES = Set.of("INCIDENT_USER", "INCIDENT_ADMIN");

    @Bean
    JwtDecoder jwtDecoder(
            @Value("${app.auth.jwk-set-uri}") String jwkSetUri,
            @Value("${app.auth.issuer}") String issuer,
            @Value("${app.auth.allowed-audiences}") String configuredAudiences) {
        NimbusJwtDecoder decoder = NimbusJwtDecoder.withJwkSetUri(jwkSetUri)
                .jwsAlgorithm(SignatureAlgorithm.RS256)
                .build();

        Set<String> audiences = Arrays.stream(configuredAudiences.split(","))
                .map(String::trim)
                .filter(value -> !value.isEmpty())
                .collect(Collectors.toUnmodifiableSet());
        OAuth2TokenValidator<Jwt> audienceValidator = jwt -> jwt.getAudience().size() == 1
                && audiences.contains(jwt.getAudience().get(0))
                ? OAuth2TokenValidatorResult.success()
                : failure("Token audience is not valid for Incident Agent");
        OAuth2TokenValidator<Jwt> applicationValidator = jwt ->
                APPLICATION.equals(jwt.getClaimAsString("application"))
                        ? OAuth2TokenValidatorResult.success()
                        : failure("Token is not issued for Incident Agent");
        OAuth2TokenValidator<Jwt> rolesValidator = jwt -> {
            Object roles = jwt.getClaims().get("roles");
            return roles instanceof List<?> roleList && !roleList.isEmpty()
                    && roleList.stream().allMatch(role ->
                            role instanceof String value && INCIDENT_ROLES.contains(value))
                    ? OAuth2TokenValidatorResult.success()
                    : failure("Token contains missing or non-Incident Agent roles");
        };
        OAuth2TokenValidator<Jwt> subjectValidator = jwt -> {
            String subject = jwt.getSubject();
            try {
                return subject != null && UUID.fromString(subject).toString().equals(subject)
                        ? OAuth2TokenValidatorResult.success()
                        : failure("Central subject must be a canonical UUID");
            } catch (IllegalArgumentException exception) {
                return failure("Central subject must be a canonical UUID");
            }
        };
        OAuth2TokenValidator<Jwt> expirationValidator = jwt -> jwt.getExpiresAt() != null
                ? OAuth2TokenValidatorResult.success()
                : failure("Token expiration is required");

        decoder.setJwtValidator(new DelegatingOAuth2TokenValidator<>(
                new JwtTimestampValidator(),
                new JwtIssuerValidator(issuer),
                audienceValidator,
                applicationValidator,
                rolesValidator,
                subjectValidator,
                expirationValidator));
        return decoder;
    }

    private static OAuth2TokenValidatorResult failure(String description) {
        return OAuth2TokenValidatorResult.failure(new OAuth2Error("invalid_token", description, null));
    }
}
