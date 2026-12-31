package ru.spiritus.web.controller;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import ru.spiritus.application.service.ServerCertService;

import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/** #694: GET /api/server-cert.pem открыт без авторизации; нет файла / каталог / не PEM — «сертификата нет». */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class ServerCertControllerTest {
    static Path dir;
    static Path pem;

    private static void keytool(String... args) throws Exception {
        String[] cmd = new String[args.length + 1];
        cmd[0] = Path.of(System.getProperty("java.home"), "bin", "keytool").toString();
        System.arraycopy(args, 0, cmd, 1, args.length);
        Process p = new ProcessBuilder(cmd).redirectErrorStream(true).start();
        byte[] out = p.getInputStream().readAllBytes();
        assertEquals(0, p.waitFor(), new String(out));
    }

    @DynamicPropertySource
    static void props(DynamicPropertyRegistry r) throws Exception {
        dir = Files.createTempDirectory("spiritus-cert");
        pem = dir.resolve("server.crt");
        String ks = dir.resolve("ks.p12").toString();
        keytool("-genkeypair", "-alias", "t", "-keyalg", "RSA", "-keysize", "2048", "-dname", "CN=spiritus-test",
                "-validity", "2", "-keystore", ks, "-storetype", "PKCS12", "-storepass", "changeit");
        keytool("-exportcert", "-rfc", "-alias", "t", "-keystore", ks, "-storepass", "changeit", "-file", pem.toString());
        r.add("spiritus.bots.server-cert-path", () -> pem.toString());
        r.add("spiritus.public-url", () -> "https://example.test:7788/");
    }

    @Autowired MockMvc mockMvc;
    @Autowired ServerCertService service;

    @Test
    void servedWithoutAuth() throws Exception {
        mockMvc.perform(get("/api/server-cert.pem")).andExpect(status().isOk())
                .andExpect(content().contentTypeCompatibleWith("application/x-pem-file"))
                .andExpect(content().string(org.hamcrest.Matchers.containsString("BEGIN CERTIFICATE")));
        String fp = service.fingerprint().orElseThrow();
        assertTrue(fp.matches("([0-9A-F]{2}:){31}[0-9A-F]{2}"), fp);
        assertEquals("https://example.test:7788/api/server-cert.pem", service.downloadUrl());
        assertTrue(service.messageBlock().contains(fp));
    }

    @Test
    void missingDirectoryOrGarbageMeansNoCertificate() throws Exception {
        assertTrue(new ServerCertService(dir.resolve("nope.crt").toString(), "").pem().isEmpty());
        ServerCertService asDir = new ServerCertService(dir.toString(), ""); // docker создаёт каталог на месте источника
        assertTrue(asDir.pem().isEmpty());
        assertEquals("", asDir.messageBlock());
        Path junk = Files.writeString(dir.resolve("junk.crt"), "not a pem");
        assertTrue(new ServerCertService(junk.toString(), "").pem().isEmpty());
        Path fake = Files.writeString(dir.resolve("fake.crt"), "-----BEGIN CERTIFICATE-----\nAAAA\n-----END CERTIFICATE-----\n");
        ServerCertService fakeSvc = new ServerCertService(fake.toString(), "");
        assertTrue(fakeSvc.fingerprint().isEmpty());
        assertEquals("", fakeSvc.messageBlock());
    }
}
