package io.github.ondrakodat.codevisualiser.repository;

import java.net.InetAddress;
import java.net.URI;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class ImportDestinationPolicyTest {

    private final ImportDestinationPolicy policy = new ImportDestinationPolicy("GitHub.com, gitlab.com");

    @Test
    void acceptsExactConfiguredHostsAndPreservesRepositoryPathCase() {
        assertEquals(URI.create("https://github.com/Owner/Repo.git"),
                policy.requireAllowedUrl("HTTPS://GITHUB.COM:443/Owner/Repo"));
        assertEquals(URI.create("https://gitlab.com/group/subgroup/Repo.git"),
                policy.requireAllowedUrl("https://gitlab.com/group/subgroup/Repo.git"));
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "http://github.com/owner/repo",
            "https://outside.example/owner/repo",
            "https://sub.github.com/owner/repo",
            "https://github.com.:443/owner/repo",
            "https://github.com:444/owner/repo",
            "https://user@github.com/owner/repo",
            "https://github.com/owner/repo?ref=main",
            "https://github.com/owner/repo#main",
            "https://github.com/owner",
            "https://github.com/owner/../repo",
            "https://github.com/owner/project%20name",
            "https://127.0.0.1/owner/repo"
    })
    void rejectsUnsupportedImportUrls(String url) {
        RepositoryImportException exception = assertThrows(RepositoryImportException.class,
                () -> policy.requireAllowedUrl(url));
        assertEquals(RepositoryImportException.Code.REPOSITORY_NOT_ALLOWED, exception.code());
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "0.0.0.0", "10.0.0.1", "100.64.1.1", "127.0.0.1", "169.254.1.1",
            "172.31.0.1", "192.0.2.1", "192.168.1.1", "198.18.0.1", "203.0.113.1", "240.0.0.1",
            "::1", "::ffff:127.0.0.1", "fc00::1", "fe80::1", "2001:db8::1", "2002::1", "3fff::1"
    })
    void rejectsTheEntireDnsAnswerWhenAnyAddressIsNonPublic(String address) {
        InetAddress[] addresses = {InetAddress.ofLiteral("8.8.8.8"), InetAddress.ofLiteral(address)};
        RepositoryImportException exception = assertThrows(RepositoryImportException.class,
                () -> ImportDestinationPolicy.requirePublicAddresses(addresses));
        assertEquals(RepositoryImportException.Code.DESTINATION_BLOCKED, exception.code());
    }

    @Test
    void retainsOnlyAnEntirelyPublicDnsAnswer() {
        InetAddress[] addresses = {InetAddress.ofLiteral("8.8.8.8"), InetAddress.ofLiteral("2606:4700::1111")};
        assertArrayEquals(addresses, ImportDestinationPolicy.requirePublicAddresses(addresses));
        assertThrows(RepositoryImportException.class,
                () -> ImportDestinationPolicy.requirePublicAddresses(new InetAddress[0]));
    }

    @Test
    void rejectsInvalidAllowlistConfiguration() {
        assertThrows(IllegalArgumentException.class, () -> new ImportDestinationPolicy("127.0.0.1"));
        assertThrows(IllegalArgumentException.class, () -> new ImportDestinationPolicy("*.github.com"));
    }
}
