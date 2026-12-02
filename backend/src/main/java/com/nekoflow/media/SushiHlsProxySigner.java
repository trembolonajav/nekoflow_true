package com.nekoflow.media;

import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Clock;
import java.time.Instant;
import java.util.Base64;
import java.util.UUID;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/**
 * Assina cada recurso filho de um manifesto HLS. O navegador nunca escolhe a URL
 * remota: ele recebe uma URL opaca, limitada ao episódio/fonte e com expiração.
 */
@Component
public class SushiHlsProxySigner {

    private final byte[] secret;
    private final long ttlSeconds;
    private final Clock clock;

    @Autowired
    public SushiHlsProxySigner(@Value("${nekoflow.media.signing-secret}") String secret,
                               @Value("${nekoflow.sushi-animes.proxy-url-ttl-seconds:900}") long ttlSeconds) {
        this(secret, ttlSeconds, Clock.systemUTC());
    }

    SushiHlsProxySigner(String secret, long ttlSeconds, Clock clock) {
        if (secret == null || secret.length() < 16) {
            throw new IllegalStateException("nekoflow.media.signing-secret precisa ter ao menos 16 caracteres");
        }
        if (ttlSeconds < 30 || ttlSeconds > 86_400) {
            throw new IllegalStateException("TTL do proxy HLS fora do intervalo seguro");
        }
        this.secret = secret.getBytes(StandardCharsets.UTF_8);
        this.ttlSeconds = ttlSeconds;
        this.clock = clock;
    }

    record Signed(String url, Instant expiresAt) { }

    Signed sign(UUID episodeId, UUID sourceId, URI upstream) {
        Instant expires = clock.instant().plusSeconds(ttlSeconds);
        String encoded = Base64.getUrlEncoder().withoutPadding()
                .encodeToString(upstream.toASCIIString().getBytes(StandardCharsets.UTF_8));
        String signature = signature(episodeId, sourceId, expires.getEpochSecond(), encoded);
        String url = "/api/v1/episodes/" + episodeId + "/playback/sources/" + sourceId
                + "/stream/resource?u=" + encoded + "&expires=" + expires.getEpochSecond()
                + "&signature=" + signature;
        return new Signed(url, expires);
    }

    URI verify(UUID episodeId, UUID sourceId, String encoded, long expires, String suppliedSignature) {
        long now = clock.instant().getEpochSecond();
        if (expires < now || expires > now + ttlSeconds + 5 || encoded == null || encoded.length() > 8192
                || suppliedSignature == null) {
            throw new IllegalArgumentException("Recurso HLS expirado ou inválido.");
        }
        byte[] expected = signature(episodeId, sourceId, expires, encoded).getBytes(StandardCharsets.US_ASCII);
        byte[] supplied = suppliedSignature.getBytes(StandardCharsets.US_ASCII);
        if (!MessageDigest.isEqual(expected, supplied)) {
            throw new IllegalArgumentException("Assinatura do recurso HLS inválida.");
        }
        try {
            byte[] decoded = Base64.getUrlDecoder().decode(encoded);
            return URI.create(new String(decoded, StandardCharsets.UTF_8));
        } catch (RuntimeException error) {
            throw new IllegalArgumentException("Recurso HLS inválido.", error);
        }
    }

    private String signature(UUID episodeId, UUID sourceId, long expires, String encoded) {
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(secret, "HmacSHA256"));
            String value = episodeId + "\n" + sourceId + "\n" + expires + "\n" + encoded;
            return Base64.getUrlEncoder().withoutPadding()
                    .encodeToString(mac.doFinal(value.getBytes(StandardCharsets.UTF_8)));
        } catch (Exception error) {
            throw new IllegalStateException("Não foi possível assinar o recurso HLS.", error);
        }
    }
}
