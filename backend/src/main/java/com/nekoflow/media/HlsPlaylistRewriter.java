package com.nekoflow.media;

import java.net.URI;
import java.util.function.Function;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Reescreve todas as referências remotas de um manifesto HLS para URLs locais assinadas. */
final class HlsPlaylistRewriter {

    private static final Pattern URI_ATTRIBUTE = Pattern.compile("URI=\"([^\"]+)\"");

    private HlsPlaylistRewriter() { }

    static String rewrite(String manifest, URI manifestUri, Function<URI, String> localUrl) {
        if (manifest == null || !manifest.stripLeading().startsWith("#EXTM3U")) {
            throw new IllegalArgumentException("Manifesto HLS inválido.");
        }
        String[] lines = manifest.replace("\r\n", "\n").replace('\r', '\n').split("\n", -1);
        StringBuilder out = new StringBuilder(manifest.length() + 512);
        for (int i = 0; i < lines.length; i++) {
            String line = lines[i];
            if (!line.isBlank() && !line.startsWith("#")) {
                line = localUrl.apply(resolve(manifestUri, line.strip()));
            } else if (line.startsWith("#")) {
                Matcher matcher = URI_ATTRIBUTE.matcher(line);
                StringBuffer replaced = new StringBuffer();
                while (matcher.find()) {
                    String url = localUrl.apply(resolve(manifestUri, matcher.group(1)));
                    matcher.appendReplacement(replaced, Matcher.quoteReplacement("URI=\"" + url + "\""));
                }
                matcher.appendTail(replaced);
                line = replaced.toString();
            }
            out.append(line);
            if (i + 1 < lines.length) out.append('\n');
        }
        return out.toString();
    }

    private static URI resolve(URI base, String reference) {
        if (reference == null || reference.isBlank() || reference.length() > 4096
                || reference.chars().anyMatch(c -> c < 0x20 || c == 0x7f) || reference.indexOf('\\') >= 0) {
            throw new IllegalArgumentException("Referência HLS inválida.");
        }
        try {
            URI resolved = base.resolve(URI.create(reference)).normalize();
            if (resolved.getFragment() != null) {
                resolved = new URI(resolved.getScheme(), resolved.getRawAuthority(), resolved.getRawPath(),
                        resolved.getRawQuery(), null);
            }
            return resolved;
        } catch (Exception error) {
            throw new IllegalArgumentException("Referência HLS inválida.", error);
        }
    }
}
