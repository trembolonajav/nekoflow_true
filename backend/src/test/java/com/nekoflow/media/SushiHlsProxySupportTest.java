package com.nekoflow.media;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.net.URI;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class SushiHlsProxySupportTest {

    private static final Instant NOW = Instant.parse("2026-12-01T12:00:00Z");
    private static final UUID EPISODE = UUID.fromString("00000000-0000-0000-0000-000000000001");
    private static final UUID SOURCE = UUID.fromString("00000000-0000-0000-0000-000000000002");

    @Test
    void signedResourceIsBoundToEpisodeSourceUrlAndExpiry() {
        SushiHlsProxySigner signer = new SushiHlsProxySigner("test-secret-at-least-16", 300,
                Clock.fixed(NOW, ZoneOffset.UTC));
        URI upstream = URI.create("https://cdn.example.test/hls/seg-1.webp?token=x");
        SushiHlsProxySigner.Signed signed = signer.sign(EPISODE, SOURCE, upstream);
        URI local = URI.create("http://local.test" + signed.url());
        String encoded = query(local, "u");
        long expires = Long.parseLong(query(local, "expires"));
        String signature = query(local, "signature");

        assertThat(signer.verify(EPISODE, SOURCE, encoded, expires, signature)).isEqualTo(upstream);
        assertThatThrownBy(() -> signer.verify(UUID.randomUUID(), SOURCE, encoded, expires, signature))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> signer.verify(EPISODE, SOURCE, encoded, expires, signature + "x"))
                .isInstanceOf(IllegalArgumentException.class);
        SushiHlsProxySigner expired = new SushiHlsProxySigner("test-secret-at-least-16", 300,
                Clock.fixed(NOW.plusSeconds(301), ZoneOffset.UTC));
        assertThatThrownBy(() -> expired.verify(EPISODE, SOURCE, encoded, expires, signature))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void rewritesSegmentsVariantsKeysAndMapsIncludingWebpSegments() {
        URI base = URI.create("https://cdn.example.test/a/master/index.m3u8?token=abc");
        String playlist = """
                #EXTM3U
                #EXT-X-KEY:METHOD=AES-128,URI="keys/key.bin?x=1"
                #EXT-X-MAP:URI="init.mp4"
                #EXTINF:10,
                ../segments/seg-1-v1-a1.webp?part=1
                #EXT-X-STREAM-INF:BANDWIDTH=800000
                low/playlist.m3u8
                """;
        String rewritten = HlsPlaylistRewriter.rewrite(playlist, base,
                uri -> "/local?target=" + uri.toASCIIString());

        assertThat(rewritten).contains("URI=\"/local?target=https://cdn.example.test/a/master/keys/key.bin?x=1\"")
                .contains("URI=\"/local?target=https://cdn.example.test/a/master/init.mp4\"")
                .contains("/local?target=https://cdn.example.test/a/segments/seg-1-v1-a1.webp?part=1")
                .contains("/local?target=https://cdn.example.test/a/master/low/playlist.m3u8");
    }

    @Test
    void resourceValidationRejectsSsrFShapesAndUnexpectedHosts() {
        Set<String> allowed = Set.of("cdn.example.test");
        assertThat(SushiAnimesProvider.validateResourceUri(
                URI.create("https://cdn.example.test/hls/segment.webp?x=1"), allowed).getHost())
                .isEqualTo("cdn.example.test");
        for (String value : new String[]{
                "http://cdn.example.test/x", "https://evil.example.test/x",
                "https://127.0.0.1/x", "https://user@cdn.example.test/x",
                "https://cdn.example.test:8443/x", "https://cdn.example.test/x#fragment"}) {
            assertThatThrownBy(() -> SushiAnimesProvider.validateResourceUri(URI.create(value), allowed))
                    .as(value).isInstanceOf(SushiAnimesProvider.ProviderException.class);
        }
    }

    private static String query(URI uri, String name) {
        for (String item : uri.getRawQuery().split("&")) {
            int separator = item.indexOf('=');
            if (separator > 0 && item.substring(0, separator).equals(name)) return item.substring(separator + 1);
        }
        throw new AssertionError("Parâmetro ausente: " + name);
    }
}
