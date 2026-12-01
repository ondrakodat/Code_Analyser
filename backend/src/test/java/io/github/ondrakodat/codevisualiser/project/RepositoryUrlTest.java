package io.github.ondrakodat.codevisualiser.project;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class RepositoryUrlTest {

    @Test
    void normalizesSchemeAndHostWithoutChangingPathCase() {
        assertEquals("https://example.com/Team/Repo.git",
                RepositoryUrl.normalize("  HTTPS://EXAMPLE.COM:443/Team/Repo.git  "));
    }

    @Test
    void limitsTheFinalEncodedValue() {
        String prefix = "https://example.com/";
        String maximalUrl = prefix + "x".repeat(RepositoryUrl.MAX_LENGTH - prefix.length());
        assertEquals(maximalUrl, RepositoryUrl.normalize(maximalUrl));
        assertThrows(RepositoryUrl.InvalidRepositoryUrlException.class,
                () -> RepositoryUrl.normalize(maximalUrl + "x"));
        assertThrows(RepositoryUrl.InvalidRepositoryUrlException.class,
                () -> RepositoryUrl.normalize(prefix + "á".repeat(400)));
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = {
            " ",
            "not a URL",
            "http://example.com/group/repo",
            "https://",
            "https://example.com/",
            "https://example.com:8443/group/repo",
            "https://name:password@example.com/group/repo",
            "https://example.com/group/repo?token=secret",
            "https://example.com/group/repo#ref"
    })
    void rejectsUnsupportedRegistrationUrls(String url) {
        assertThrows(RepositoryUrl.InvalidRepositoryUrlException.class, () -> RepositoryUrl.normalize(url));
    }
}
