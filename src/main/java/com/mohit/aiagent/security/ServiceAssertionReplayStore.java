package com.mohit.aiagent.security;

public interface ServiceAssertionReplayStore {
    boolean consume(String tokenId, String issuer, String audience);
}
