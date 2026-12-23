package ru.spiritus.integration;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import ru.spiritus.application.port.out.RetentionPort;
import ru.spiritus.application.service.AttachmentService;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/** #313 (P1 #11): очистка ключей идемпотентности, мёртвых сессий и брошенных дозагрузок с временными файлами. */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class RetentionIntegrationTest {
    @Autowired MockMvc mockMvc;
    @Autowired ObjectMapper objectMapper;
    @Autowired RetentionPort retention;
    @Autowired AttachmentService attachments;
    @Value("${spiritus.upload.tmp-dir:${java.io.tmpdir}/spiritus-uploads}") String tmpDir;

    private JsonNode json(MvcResult r) throws Exception { return objectMapper.readTree(r.getResponse().getContentAsString()); }

    @Test
    void purgesOldServiceRows() throws Exception {
        JsonNode alice = json(mockMvc.perform(post("/api/auth/register").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"username\":\"rtalice\",\"displayName\":\"A\",\"password\":\"password123\"}"))
                .andExpect(status().isCreated()).andReturn());
        JsonNode bob = json(mockMvc.perform(post("/api/auth/register").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"username\":\"rtbob\",\"displayName\":\"B\",\"password\":\"password123\"}"))
                .andExpect(status().isCreated()).andReturn());
        String token = "Bearer " + alice.get("accessToken").asText();
        String chat = json(mockMvc.perform(post("/api/chats").header("Authorization", token).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"type\":\"DIRECT\",\"participantIds\":[\"" + bob.get("id").asText() + "\"]}"))
                .andExpect(status().isCreated()).andReturn()).get("id").asText();
        mockMvc.perform(post("/api/chats/{c}/messages", chat).header("Authorization", token).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"body\":\"hi\",\"clientNonce\":\"" + UUID.randomUUID() + "\"}"))
                .andExpect(status().isCreated());
        String upload = json(mockMvc.perform(post("/api/attachments/uploads").header("Authorization", token).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"fileName\":\"big.bin\",\"contentType\":\"application/octet-stream\",\"sizeBytes\":100}"))
                .andExpect(status().isCreated()).andReturn()).get("uploadId").asText();
        mockMvc.perform(put("/api/attachments/uploads/{id}", upload).param("offset", "0").header("Authorization", token)
                        .contentType(MediaType.APPLICATION_OCTET_STREAM).content(new byte[10]))
                .andExpect(status().isOk());
        long tempFiles = countTemp();

        // «сейчас» — граница: свежие строки не трогаем
        assertEquals(0, retention.deleteSendDedupBefore(Instant.now().minus(Duration.ofDays(1))));
        assertEquals(0, attachments.purgeStaleUploads(Instant.now().minus(Duration.ofDays(1)), 10));
        mockMvc.perform(get("/api/attachments/uploads/{id}", upload).header("Authorization", token)).andExpect(status().isOk());

        // граница в будущем — всё служебное считается старым
        Instant future = Instant.now().plus(Duration.ofDays(400));
        assertTrue(retention.deleteSendDedupBefore(future) >= 1);
        assertTrue(retention.deleteDeadSessionsBefore(future) >= 1);
        assertTrue(attachments.purgeStaleUploads(future, 10) >= 1);
        mockMvc.perform(get("/api/attachments/uploads/{id}", upload).header("Authorization", token)).andExpect(status().isNotFound());
        assertTrue(tempFiles > 0 && countTemp() < tempFiles, "временный файл брошенной загрузки удалён");
    }

    private long countTemp() throws Exception {
        Path dir = Path.of(tmpDir);
        if (!Files.isDirectory(dir)) return 0;
        try (var s = Files.list(dir)) { return s.count(); }
    }
}
