package io.github.ondrakodat.codevisualiser.repository;

import java.net.InetAddress;
import java.net.URI;
import java.net.URISyntaxException;
import java.net.UnknownHostException;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import static io.github.ondrakodat.codevisualiser.repository.RepositoryImportException.Code.DESTINATION_BLOCKED;
import static io.github.ondrakodat.codevisualiser.repository.RepositoryImportException.Code.REPOSITORY_NOT_ALLOWED;
import static io.github.ondrakodat.codevisualiser.repository.RepositoryImportException.Code.REPOSITORY_UNAVAILABLE;

@Component
public class ImportDestinationPolicy {

    private static final Pattern DNS_NAME = Pattern.compile(
            "(?=.{1,253}$)(?:[a-z0-9](?:[a-z0-9-]{0,61}[a-z0-9])?\\.)+[a-z][a-z0-9-]{0,62}");
    private static final Pattern REPOSITORY_PATH = Pattern.compile("(?:/[A-Za-z0-9._-]+){2,16}");
    private static final Network IPV6_GLOBAL_UNICAST = Network.parse("2000::/3");
    private static final List<Network> BLOCKED_NETWORKS = List.of(
            "0.0.0.0/8", "10.0.0.0/8", "100.64.0.0/10", "127.0.0.0/8", "169.254.0.0/16",
            "172.16.0.0/12", "192.0.0.0/24", "192.0.2.0/24", "192.88.99.0/24", "192.168.0.0/16",
            "198.18.0.0/15", "198.51.100.0/24", "203.0.113.0/24", "224.0.0.0/3",
            "2001::/23", "2001:db8::/32", "2002::/16", "3fff::/20")
            .stream().map(Network::parse).toList();

    private final Set<String> allowedHosts;

    public ImportDestinationPolicy(@Value("${code-visualiser.import.allowed-hosts:github.com}") String configuredHosts) {
        allowedHosts = Arrays.stream(configuredHosts.split(",", -1))
                .map(String::strip)
                .map(host -> host.toLowerCase(Locale.ROOT))
                .collect(Collectors.toUnmodifiableSet());
        if (allowedHosts.stream().anyMatch(host -> !DNS_NAME.matcher(host).matches())) {
            throw new IllegalArgumentException("Import allowed hosts must be exact DNS names");
        }
    }

    public URI requireAllowedUrl(String repositoryUrl) {
        if (repositoryUrl == null || repositoryUrl.length() > 2048) {
            throw new RepositoryImportException(REPOSITORY_NOT_ALLOWED);
        }
        URI uri;
        try {
            uri = new URI(repositoryUrl);
        } catch (URISyntaxException exception) {
            throw new RepositoryImportException(REPOSITORY_NOT_ALLOWED);
        }

        String host = uri.getHost();
        String path = uri.getRawPath();
        if (!"https".equalsIgnoreCase(uri.getScheme()) || host == null
                || !allowedHosts.contains(host.toLowerCase(Locale.ROOT))
                || uri.getRawUserInfo() != null || uri.getRawQuery() != null || uri.getRawFragment() != null
                || (uri.getPort() != -1 && uri.getPort() != 443)
                || path == null || !REPOSITORY_PATH.matcher(path).matches()
                || Arrays.stream(path.split("/")).anyMatch(segment -> segment.equals(".") || segment.equals(".."))) {
            throw new RepositoryImportException(REPOSITORY_NOT_ALLOWED);
        }
        String gitPath = path.endsWith(".git") ? path : path + ".git";
        return URI.create("https://" + host.toLowerCase(Locale.ROOT) + gitPath);
    }

    InetAddress[] resolvePublicAddresses(String host) {
        if (!allowedHosts.contains(host.toLowerCase(Locale.ROOT))) {
            throw new RepositoryImportException(DESTINATION_BLOCKED);
        }
        try {
            return requirePublicAddresses(InetAddress.getAllByName(host));
        } catch (UnknownHostException exception) {
            throw new RepositoryImportException(REPOSITORY_UNAVAILABLE);
        }
    }

    static InetAddress[] requirePublicAddresses(InetAddress[] addresses) {
        if (addresses.length == 0 || Arrays.stream(addresses).anyMatch(address -> !isPublicAddress(address))) {
            throw new RepositoryImportException(DESTINATION_BLOCKED);
        }
        return addresses;
    }

    private static boolean isPublicAddress(InetAddress address) {
        byte[] bytes = address.getAddress();
        return (bytes.length == 4 || IPV6_GLOBAL_UNICAST.contains(bytes))
                && BLOCKED_NETWORKS.stream().noneMatch(network -> network.contains(bytes));
    }

    private record Network(byte[] prefix, int bits) {

        static Network parse(String cidr) {
            String[] parts = cidr.split("/");
            return new Network(InetAddress.ofLiteral(parts[0]).getAddress(), Integer.parseInt(parts[1]));
        }

        boolean contains(byte[] address) {
            if (address.length != prefix.length) {
                return false;
            }
            int wholeBytes = bits / Byte.SIZE;
            if (!Arrays.equals(address, 0, wholeBytes, prefix, 0, wholeBytes)) {
                return false;
            }
            int tailBits = bits % Byte.SIZE;
            int mask = 0xff << (Byte.SIZE - tailBits);
            return tailBits == 0 || ((address[wholeBytes] ^ prefix[wholeBytes]) & mask) == 0;
        }
    }
}
