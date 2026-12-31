package ru.spiritus.botapi;

import javax.net.ssl.SSLContext;
import javax.net.ssl.SSLEngine;
import javax.net.ssl.TrustManager;
import javax.net.ssl.X509ExtendedTrustManager;
import java.io.ByteArrayInputStream;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.cert.CertificateException;
import java.security.cert.CertificateFactory;
import java.security.cert.X509Certificate;
import java.util.Arrays;

/**
 * TLS для webhook с собственным сертификатом бота (как {@code certificate} в Telegram): доверяем только ему.
 * Лист цепочки сервера обязан совпасть с сохранённым сертификатом; имя хоста не проверяем, системные CA не используются.
 */
final class WebhookTls {
    private WebhookTls() {}

    /** Разбирает PEM (первый сертификат); не PEM / битый -> IllegalArgumentException. */
    static X509Certificate parsePem(String pem) {
        if (pem == null || !pem.contains("BEGIN CERTIFICATE")) throw new IllegalArgumentException("not a PEM certificate");
        try {
            return (X509Certificate) CertificateFactory.getInstance("X.509")
                    .generateCertificate(new ByteArrayInputStream(pem.getBytes(StandardCharsets.UTF_8)));
        } catch (GeneralSecurityException | ClassCastException e) {
            throw new IllegalArgumentException("bad certificate", e);
        }
    }

    static SSLContext pinnedContext(X509Certificate pinned) throws GeneralSecurityException {
        SSLContext ctx = SSLContext.getInstance("TLS");
        ctx.init(null, new TrustManager[]{new PinnedTrustManager(pinned)}, null);
        return ctx;
    }

    private static final class PinnedTrustManager extends X509ExtendedTrustManager {
        private final X509Certificate pinned;

        PinnedTrustManager(X509Certificate pinned) {
            this.pinned = pinned;
        }

        private void check(X509Certificate[] chain) throws CertificateException {
            if (chain == null || chain.length == 0 || !Arrays.equals(chain[0].getEncoded(), pinned.getEncoded())) {
                throw new CertificateException("server certificate does not match the pinned webhook certificate");
            }
        }

        private static void noClients() throws CertificateException {
            throw new CertificateException("client auth not supported");
        }

        @Override public void checkServerTrusted(X509Certificate[] chain, String authType) throws CertificateException { check(chain); }
        @Override public void checkServerTrusted(X509Certificate[] chain, String authType, Socket socket) throws CertificateException { check(chain); }
        @Override public void checkServerTrusted(X509Certificate[] chain, String authType, SSLEngine engine) throws CertificateException { check(chain); }
        @Override public void checkClientTrusted(X509Certificate[] chain, String authType) throws CertificateException { noClients(); }
        @Override public void checkClientTrusted(X509Certificate[] chain, String authType, Socket socket) throws CertificateException { noClients(); }
        @Override public void checkClientTrusted(X509Certificate[] chain, String authType, SSLEngine engine) throws CertificateException { noClients(); }
        @Override public X509Certificate[] getAcceptedIssuers() { return new X509Certificate[]{pinned}; }
    }
}
