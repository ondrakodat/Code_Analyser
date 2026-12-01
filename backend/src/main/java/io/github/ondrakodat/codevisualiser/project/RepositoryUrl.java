package io.github.ondrakodat.codevisualiser.project;

import java.net.URI;
import java.net.URISyntaxException;
import java.util.Locale;

final class RepositoryUrl {

    static final int MAX_LENGTH = 2048;

    private RepositoryUrl() {
    }

    static String normalize(String value) {
        if (value == null || value.length() > MAX_LENGTH) {
            throw new InvalidRepositoryUrlException();
        }

        URI url;
        try {
            url = new URI(value.strip());
        } catch (URISyntaxException exception) {
            throw new InvalidRepositoryUrlException();
        }

        String path = url.getRawPath();
        if (!"https".equalsIgnoreCase(url.getScheme()) || url.getHost() == null
                || url.getRawUserInfo() != null || url.getRawQuery() != null || url.getRawFragment() != null
                || (url.getPort() != -1 && url.getPort() != 443)
                || path == null || path.length() < 2) {
            throw new InvalidRepositoryUrlException();
        }

        String host = url.getHost().toLowerCase(Locale.ROOT);
        String normalized = URI.create("https://" + host + path).toASCIIString();
        if (normalized.length() > MAX_LENGTH) {
            throw new InvalidRepositoryUrlException();
        }
        return normalized;
    }

    static final class InvalidRepositoryUrlException extends RuntimeException {
    }
}
