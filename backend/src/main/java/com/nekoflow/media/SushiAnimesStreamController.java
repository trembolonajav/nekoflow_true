package com.nekoflow.media;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.UUID;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.servlet.mvc.method.annotation.StreamingResponseBody;

/** Proxy Range autorizado: transmite bytes da CDN sem materializar o arquivo em memória. */
@RestController
public class SushiAnimesStreamController {
    private static final String PROVIDER_CODE = "SUSHI_ANIMES_CDN";
    private static final int MAX_PLAYLIST_BYTES = 2 * 1024 * 1024;
    private final JdbcClient jdbc;
    private final SushiAnimesProvider sushi;
    private final SushiHlsProxySigner signer;

    public SushiAnimesStreamController(JdbcClient jdbc, SushiAnimesProvider sushi, SushiHlsProxySigner signer) {
        this.jdbc = jdbc;
        this.sushi = sushi;
        this.signer = signer;
    }

    @GetMapping("/api/v1/episodes/{episodeId}/playback/sources/{sourceId}/stream")
    public ResponseEntity<StreamingResponseBody> stream(
            @PathVariable UUID episodeId, @PathVariable UUID sourceId,
            @RequestHeader(name = HttpHeaders.RANGE, required = false) String range) {
        String page = sourcePage(episodeId, sourceId);
        return transmit(episodeId, sourceId, sushi.resolve(page).url(), range);
    }

    @GetMapping("/api/v1/episodes/{episodeId}/playback/sources/{sourceId}/stream/resource")
    public ResponseEntity<StreamingResponseBody> resource(
            @PathVariable UUID episodeId, @PathVariable UUID sourceId,
            @RequestParam("u") String encoded, @RequestParam long expires, @RequestParam String signature,
            @RequestHeader(name = HttpHeaders.RANGE, required = false) String range) {
        sourcePage(episodeId, sourceId); // revalida vínculo, publicação e provedor a cada recurso.
        final URI target;
        try {
            target = sushi.validatedResource(signer.verify(episodeId, sourceId, encoded, expires, signature));
        } catch (IllegalArgumentException | SushiAnimesProvider.ProviderException error) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Recurso HLS indisponível.");
        }
        return transmit(episodeId, sourceId, target, range);
    }

    private String sourcePage(UUID episodeId, UUID sourceId) {
        return jdbc.sql("""
                SELECT es.source_url FROM episode_source es
                JOIN media_provider p ON p.id=es.provider_id
                JOIN episode e ON e.id=es.episode_id
                JOIN season se ON se.id=e.season_id
                JOIN work w ON w.id=se.work_id
                WHERE es.id=? AND es.episode_id=? AND es.enabled AND p.enabled AND p.code=?
                  AND se.visibility='PUBLISHED' AND w.visibility='PUBLISHED' AND w.merged_into_id IS NULL
                  AND (es.available_from IS NULL OR es.available_from <= now())
                  AND (es.available_until IS NULL OR es.available_until > now())
                """).params(sourceId, episodeId, PROVIDER_CODE).query(String.class).optional()
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Fonte Sushi Animes indisponível."));
    }

    private ResponseEntity<StreamingResponseBody> transmit(UUID episodeId, UUID sourceId, URI target, String range) {
        final SushiAnimesProvider.MediaResponse upstream;
        try {
            upstream = sushi.open(target, range);
        } catch (IllegalArgumentException error) {
            throw new ResponseStatusException(HttpStatus.REQUESTED_RANGE_NOT_SATISFIABLE, error.getMessage());
        } catch (SushiAnimesProvider.ProviderException error) {
            throw new ResponseStatusException(HttpStatus.BAD_GATEWAY, error.getMessage(), error);
        }
        if (upstream.status() != 200 && upstream.status() != 206 && upstream.status() != 416) {
            close(upstream.body());
            throw new ResponseStatusException(HttpStatus.BAD_GATEWAY,
                    "CDN Sushi Animes respondeu HTTP " + upstream.status() + ".");
        }
        HttpHeaders headers = new HttpHeaders();
        copy(upstream, headers, "Content-Type");
        copy(upstream, headers, "Content-Length");
        copy(upstream, headers, "Content-Range");
        copy(upstream, headers, "Accept-Ranges");
        copy(upstream, headers, "Cache-Control");
        copy(upstream, headers, "ETag");
        copy(upstream, headers, "Last-Modified");
        if (!headers.containsKey(HttpHeaders.ACCEPT_RANGES)) headers.set(HttpHeaders.ACCEPT_RANGES, "bytes");
        if (upstream.status() == 416) {
            close(upstream.body());
            StreamingResponseBody empty = output -> { };
            return ResponseEntity.status(416).headers(headers).body(empty);
        }
        if (playlist(upstream)) {
            try (InputStream input = upstream.body()) {
                String manifest = new String(readLimited(input, MAX_PLAYLIST_BYTES), StandardCharsets.UTF_8);
                String rewritten = HlsPlaylistRewriter.rewrite(manifest, upstream.url(), child -> {
                    URI allowed = sushi.validatedResource(child);
                    return signer.sign(episodeId, sourceId, allowed).url();
                });
                byte[] body = rewritten.getBytes(StandardCharsets.UTF_8);
                headers.set(HttpHeaders.CONTENT_TYPE, "application/vnd.apple.mpegurl");
                headers.setContentLength(body.length);
                headers.set(HttpHeaders.CACHE_CONTROL, "private, max-age=60");
                headers.remove(HttpHeaders.CONTENT_RANGE);
                StreamingResponseBody playlistBody = output -> {
                    output.write(body);
                    output.flush();
                };
                return ResponseEntity.status(upstream.status()).headers(headers).body(playlistBody);
            } catch (IllegalArgumentException error) {
                throw new ResponseStatusException(HttpStatus.BAD_GATEWAY, error.getMessage(), error);
            } catch (Exception error) {
                throw new ResponseStatusException(HttpStatus.BAD_GATEWAY,
                        "Não foi possível processar o manifesto HLS.", error);
            }
        }
        StreamingResponseBody body = output -> {
            try (InputStream input = upstream.body()) {
                byte[] buffer = new byte[64 * 1024];
                int read;
                while ((read = input.read(buffer)) >= 0) {
                    output.write(buffer, 0, read);
                }
                output.flush();
            }
        };
        return ResponseEntity.status(upstream.status()).headers(headers).body(body);
    }

    private static boolean playlist(SushiAnimesProvider.MediaResponse upstream) {
        String type = upstream.headers().firstValue(HttpHeaders.CONTENT_TYPE).orElse("").toLowerCase();
        return type.contains("mpegurl") || upstream.url().getPath().toLowerCase().endsWith(".m3u8");
    }

    private static byte[] readLimited(InputStream input, int limit) throws Exception {
        ByteArrayOutputStream output = new ByteArrayOutputStream(Math.min(limit, 64 * 1024));
        byte[] buffer = new byte[16 * 1024];
        int total = 0;
        int read;
        while ((read = input.read(buffer)) >= 0) {
            total += read;
            if (total > limit) throw new IllegalArgumentException("Manifesto HLS excede o limite permitido.");
            output.write(buffer, 0, read);
        }
        return output.toByteArray();
    }

    private static void copy(SushiAnimesProvider.MediaResponse upstream, HttpHeaders target, String name) {
        upstream.headers().firstValue(name).ifPresent(value -> target.set(name, value));
    }

    private static void close(InputStream stream) {
        try { stream.close(); } catch (Exception ignored) { }
    }
}
