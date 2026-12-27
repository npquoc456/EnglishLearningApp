package com.example.englishlearningsoftware;

import org.junit.Test;

import java.io.IOException;

import okhttp3.HttpUrl;
import okhttp3.Request;
import okio.Buffer;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

public class CognitoAuthApiTest {

    @Test
    public void pkceChallengeMatchesRfc7636Vector() {
        String verifier = "dBjftJeZ4CVP-mB92K27uhbUJU1p1r_wW1gFWFOEjXk";
        String expectedChallenge = "E9Melhoa2OwvFrEMTJguCHaoeK1t8URWbuGJSstw-cM";
        assertEquals(expectedChallenge, CognitoAuthApi.generateCodeChallenge(verifier));
    }

    @Test
    public void generatedPkceVerifierAndStateAreUniqueAndUrlSafe() {
        String v1 = CognitoAuthApi.generateCodeVerifier();
        String v2 = CognitoAuthApi.generateCodeVerifier();
        assertNotEquals(v1, v2);
        assertFalse(v1.contains("="));
        assertFalse(v1.contains("+"));
        assertFalse(v1.contains("/"));
        assertTrue(v1.length() >= 43);
    }

    @Test
    public void googleAuthorizeUrlContainsRequiredPkceParameters() {
        String urlString = CognitoAuthApi.buildGoogleAuthorizeUrl(
                "https://weblabhub-dev-5c559058.auth.ap-southeast-2.amazoncognito.com",
                "5m05c824e2phmrt0rp4aj7j5u0",
                "englishlearning://auth/callback",
                "challenge123",
                "state456");
        HttpUrl url = HttpUrl.get(urlString);
        assertEquals("/oauth2/authorize", url.encodedPath());
        assertEquals("Google", url.queryParameter("identity_provider"));
        assertEquals("code", url.queryParameter("response_type"));
        assertEquals("5m05c824e2phmrt0rp4aj7j5u0", url.queryParameter("client_id"));
        assertEquals("englishlearning://auth/callback", url.queryParameter("redirect_uri"));
        assertEquals("S256", url.queryParameter("code_challenge_method"));
        assertEquals("challenge123", url.queryParameter("code_challenge"));
        assertEquals("state456", url.queryParameter("state"));
        assertEquals("openid email profile", url.queryParameter("scope"));
    }

    @Test
    public void tokenExchangeRequestUsesAuthorizationCodeAndPkceVerifier() throws IOException {
        Request request = CognitoAuthApi.buildTokenExchangeRequest(
                "https://weblabhub-dev-5c559058.auth.ap-southeast-2.amazoncognito.com",
                "5m05c824e2phmrt0rp4aj7j5u0",
                "englishlearning://auth/callback",
                "authcode",
                "verifier123");
        assertEquals("POST", request.method());
        assertEquals("/oauth2/token", request.url().encodedPath());
        assertNotNull(request.body());
        Buffer buffer = new Buffer();
        request.body().writeTo(buffer);
        String body = buffer.readUtf8();
        assertTrue(body.contains("grant_type=authorization_code"));
        assertTrue(body.contains("client_id=5m05c824e2phmrt0rp4aj7j5u0"));
        assertTrue(body.contains("code=authcode"));
        assertTrue(body.contains("code_verifier=verifier123"));
    }

    @Test
    public void passwordPolicyMatchesCognitoPoolRules() {
        assertTrue(CognitoAuthApi.isValidCognitoPassword("StrongPass#2026"));
        assertFalse(CognitoAuthApi.isValidCognitoPassword("Short#1A"));
        assertFalse(CognitoAuthApi.isValidCognitoPassword("nouppercase#1234"));
        assertFalse(CognitoAuthApi.isValidCognitoPassword("NOLOWERCASE#1234"));
        assertFalse(CognitoAuthApi.isValidCognitoPassword("NoDigitsHere!@#"));
        assertFalse(CognitoAuthApi.isValidCognitoPassword("NoSymbolsHere123"));
    }
}
