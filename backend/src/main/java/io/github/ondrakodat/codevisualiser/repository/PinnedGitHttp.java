package io.github.ondrakodat.codevisualiser.repository;

import java.io.FilterInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.Proxy;
import java.net.URI;
import java.net.URL;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;

import javax.net.ssl.SSLSocketFactory;

import org.apache.http.client.config.RequestConfig;
import org.apache.http.config.ConnectionConfig;
import org.apache.http.config.MessageConstraints;
import org.apache.http.config.SocketConfig;
import org.apache.http.conn.ssl.SSLConnectionSocketFactory;
import org.apache.http.impl.client.CloseableHttpClient;
import org.apache.http.impl.client.HttpClients;
import org.apache.http.impl.conn.DefaultRoutePlanner;
import org.apache.http.impl.conn.DefaultSchemePortResolver;
import org.eclipse.jgit.transport.http.HttpConnection;
import org.eclipse.jgit.transport.http.HttpConnectionFactory;
import org.eclipse.jgit.transport.http.apache.HttpClientConnection;

import static io.github.ondrakodat.codevisualiser.repository.RepositoryImportException.Code.DESTINATION_BLOCKED;

final class PinnedGitHttp implements HttpConnectionFactory, AutoCloseable {

    private final URI repository;
    private final ImportBudget budget;
    private final CloseableHttpClient client;
    private final ScheduledFuture<?> deadline;

    PinnedGitHttp(URI repository, ImportDestinationPolicy policy, ImportBudget budget,
                  ScheduledExecutorService deadlines) {
        this.repository = repository;
        this.budget = budget;
        int timeout = ImportBudget.SOCKET_TIMEOUT_MILLIS;
        RequestConfig requests = RequestConfig.custom()
                .setConnectTimeout(timeout).setSocketTimeout(timeout).setConnectionRequestTimeout(timeout)
                .setAuthenticationEnabled(false).build();
        MessageConstraints headers = MessageConstraints.custom().setMaxHeaderCount(64).setMaxLineLength(8192).build();
        SSLConnectionSocketFactory tls = new SSLConnectionSocketFactory(
                (SSLSocketFactory) SSLSocketFactory.getDefault(), SSLConnectionSocketFactory.getDefaultHostnameVerifier());
        client = HttpClients.custom()
                .setRoutePlanner(new DefaultRoutePlanner(DefaultSchemePortResolver.INSTANCE))
                .setDnsResolver(host -> {
                    budget.requireTime();
                    var addresses = policy.resolvePublicAddresses(host);
                    budget.requireTime();
                    return addresses;
                })
                .setSSLSocketFactory(tls)
                .setDefaultRequestConfig(requests)
                .setDefaultConnectionConfig(ConnectionConfig.custom().setMessageConstraints(headers).build())
                .setDefaultSocketConfig(SocketConfig.custom().setSoTimeout(timeout).build())
                .disableRedirectHandling().disableAutomaticRetries().disableCookieManagement()
                .disableAuthCaching().disableContentCompression()
                .build();
        deadline = deadlines.schedule(this::closeClient, ImportBudget.RUN_TIMEOUT.toNanos(), TimeUnit.NANOSECONDS);
    }

    @Override
    public HttpConnection create(URL url) throws IOException {
        return create(url, Proxy.NO_PROXY);
    }

    @Override
    public HttpConnection create(URL url, Proxy proxy) throws IOException {
        budget.requireTime();
        String path = repository.getRawPath();
        boolean refs = (path + "/info/refs").equals(url.getPath()) && "service=git-upload-pack".equals(url.getQuery());
        boolean upload = (path + "/git-upload-pack").equals(url.getPath()) && url.getQuery() == null;
        if (!"https".equals(url.getProtocol()) || !repository.getHost().equalsIgnoreCase(url.getHost())
                || (url.getPort() != -1 && url.getPort() != 443)
                || url.getUserInfo() != null || url.getRef() != null || (!refs && !upload)) {
            throw new RepositoryImportException(DESTINATION_BLOCKED);
        }
        return new HttpClientConnection(url.toString(), Proxy.NO_PROXY, client) {
            @Override
            public void setRequestMethod(String method) throws java.net.ProtocolException {
                if (!(refs ? "GET" : "POST").equals(method)) {
                    throw new RepositoryImportException(DESTINATION_BLOCKED);
                }
                super.setRequestMethod(method);
            }

            @Override
            public void setRequestProperty(String name, String value) {
                super.setRequestProperty(name, "Accept-Encoding".equalsIgnoreCase(name) ? "identity" : value);
            }

            @Override
            public int getResponseCode() throws IOException {
                int status = super.getResponseCode();
                budget.requireTime();
                if (status >= 300 && status < 400) {
                    throw new RepositoryImportException(DESTINATION_BLOCKED);
                }
                return status;
            }

            @Override
            public InputStream getInputStream() throws IOException {
                InputStream stream = super.getInputStream();
                String encoding = getHeaderField("Content-Encoding");
                if (encoding != null && !"identity".equalsIgnoreCase(encoding)) {
                    throw new RepositoryImportException(DESTINATION_BLOCKED);
                }
                return new TransferLimitedStream(stream, budget);
            }
        };
    }

    @Override
    public void close() {
        deadline.cancel(false);
        closeClient();
    }

    private void closeClient() {
        try {
            client.close();
        } catch (IOException ignored) {
            // Closing the connection manager also aborts active HTTP requests.
        }
    }

    static final class TransferLimitedStream extends FilterInputStream {

        private final ImportBudget budget;

        TransferLimitedStream(InputStream delegate, ImportBudget budget) {
            super(delegate);
            this.budget = budget;
        }

        @Override
        public int read() throws IOException {
            budget.requireTime();
            int result = in.read();
            budget.addTransferredBytes(result == -1 ? 0 : 1);
            return result;
        }

        @Override
        public int read(byte[] buffer, int offset, int length) throws IOException {
            int read = in.read(buffer, offset, budget.readLimit(length));
            budget.addTransferredBytes(read);
            return read;
        }

        @Override
        public long skip(long count) throws IOException {
            if (count <= 0) {
                return 0;
            }
            long skipped = in.skip(budget.readLimit((int) Math.min(count, Integer.MAX_VALUE)));
            budget.addTransferredBytes(Math.toIntExact(skipped));
            return skipped;
        }
    }
}
