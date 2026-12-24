package ru.spiritus.integration;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import ru.spiritus.application.port.out.CallEvent;
import ru.spiritus.application.port.out.CallEventPublisher;
import ru.spiritus.application.service.CallTimeoutJob;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/** #465: звонки 1:1 — переходы, гонки, баблы, история, адресация событий. */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class CallFlowIntegrationTest {
    @Autowired MockMvc mockMvc;
    @Autowired ObjectMapper objectMapper;
    @Autowired CallTimeoutJob timeoutJob;
    @MockitoBean CallEventPublisher events;

    private record Auth(String token, String userId, String username) {}

    private JsonNode json(MvcResult r) throws Exception { return objectMapper.readTree(r.getResponse().getContentAsString()); }
    private String bearer(Auth a) { return "Bearer " + a.token(); }

    private Auth register(String prefix) throws Exception {
        String username = prefix + UUID.randomUUID().toString().substring(0, 6);
        JsonNode b = json(mockMvc.perform(post("/api/auth/register").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"username\":\"" + username + "\",\"displayName\":\"" + username + "\",\"password\":\"password123\"}"))
                .andExpect(status().isCreated()).andReturn());
        return new Auth(b.get("accessToken").asText(), b.get("id").asText(), username);
    }

    /** Второе устройство того же пользователя: новый login = новая сессия (sid в JWT). */
    private Auth secondDevice(Auth a) throws Exception {
        JsonNode b = json(mockMvc.perform(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"username\":\"" + a.username() + "\",\"password\":\"password123\"}"))
                .andExpect(status().isOk()).andReturn());
        return new Auth(b.get("accessToken").asText(), a.userId(), a.username());
    }

    private void allowCalls(Auth a, String mode) throws Exception {
        mockMvc.perform(put("/api/users/me/privacy/calls").header("Authorization", bearer(a))
                        .contentType(MediaType.APPLICATION_JSON).content("{\"mode\":\"" + mode + "\"}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.mode").value(mode));
    }

    private String direct(Auth a, Auth b) throws Exception {
        return json(mockMvc.perform(post("/api/chats").header("Authorization", bearer(a)).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"type\":\"DIRECT\",\"participantIds\":[\"" + b.userId() + "\"]}"))
                .andReturn()).get("id").asText();
    }

    private JsonNode start(Auth caller, String chatId, boolean video) throws Exception {
        return json(mockMvc.perform(post("/api/calls").header("Authorization", bearer(caller)).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"chatId\":\"" + chatId + "\",\"video\":" + video + "}"))
                .andExpect(status().isCreated()).andReturn());
    }

    private MvcResult act(Auth a, String callId, String action, String body) throws Exception {
        var req = post("/api/calls/{id}/" + action, callId).header("Authorization", bearer(a));
        if (body != null) req = req.contentType(MediaType.APPLICATION_JSON).content(body);
        return mockMvc.perform(req).andReturn();
    }

    private JsonNode ok(Auth a, String callId, String action, String body) throws Exception {
        MvcResult r = act(a, callId, action, body);
        assertEquals(200, r.getResponse().getStatus(), r.getResponse().getContentAsString());
        return json(r);
    }

    private List<CallEvent> published() {
        ArgumentCaptor<CallEvent> c = ArgumentCaptor.forClass(CallEvent.class);
        verify(events, atLeast(0)).publish(c.capture());
        return new ArrayList<>(c.getAllValues());
    }

    private long countEvents(String type, String callId) {
        return published().stream().filter(e -> e.type().equals(type) && e.callId().toString().equals(callId)).count();
    }

    private JsonNode bubbles(Auth viewer, String chatId) throws Exception {
        return json(mockMvc.perform(get("/api/chats/{c}/messages", chatId).header("Authorization", bearer(viewer)))
                .andExpect(status().isOk()).andReturn()).get("items");
    }

    private List<JsonNode> callBubbles(Auth viewer, String chatId) throws Exception {
        List<JsonNode> out = new ArrayList<>();
        for (JsonNode m : bubbles(viewer, chatId)) if (!m.get("call").isNull()) out.add(m);
        return out;
    }

    private record Pair(Auth alice, Auth bob, String chatId) {}

    private Pair pair() throws Exception {
        Auth alice = register("ca");
        Auth bob = register("cb");
        allowCalls(bob, "EVERYONE");
        allowCalls(alice, "EVERYONE");
        return new Pair(alice, bob, direct(alice, bob));
    }

    @Test
    void startRequiresDirectChatAndParticipant() throws Exception {
        Pair p = pair();
        Auth carol = register("cc");
        String groupId = json(mockMvc.perform(post("/api/chats").header("Authorization", bearer(p.alice())).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"type\":\"GROUP\",\"title\":\"g\",\"participantIds\":[\"" + p.bob().userId() + "\"]}"))
                .andExpect(status().isCreated()).andReturn()).get("id").asText();
        mockMvc.perform(post("/api/calls").header("Authorization", bearer(p.alice())).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"chatId\":\"" + groupId + "\"}"))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("err_call_not_direct"));
        // не участник — 404
        mockMvc.perform(post("/api/calls").header("Authorization", bearer(carol)).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"chatId\":\"" + p.chatId() + "\"}"))
                .andExpect(status().isNotFound());

        JsonNode call = start(p.alice(), p.chatId(), true);
        assertEquals("RINGING", call.get("state").asText());
        assertEquals("OUT", call.get("direction").asText());
        assertEquals(p.bob().userId(), call.get("peerUserId").asText());
        assertTrue(call.get("video").asBoolean());
        // чужой звонок не виден
        mockMvc.perform(get("/api/calls/{id}", call.get("id").asText()).header("Authorization", bearer(carol)))
                .andExpect(status().isNotFound());
        // входящее событие — получателю, на все устройства
        CallEvent incoming = published().stream().filter(e -> e.type().equals(CallEvent.INCOMING)
                && e.callId().toString().equals(call.get("id").asText())).findFirst().orElseThrow();
        assertEquals(List.of(new CallEvent.Target(UUID.fromString(p.bob().userId()), null)), incoming.targets());
        // «догон» у получателя
        JsonNode active = json(mockMvc.perform(get("/api/calls/active").header("Authorization", bearer(p.bob())))
                .andExpect(status().isOk()).andReturn());
        assertEquals("IN", active.get("direction").asText());
    }

    @Test
    void repeatedStartInSameChatReturnsExistingCall() throws Exception {
        Pair p = pair();
        JsonNode first = start(p.alice(), p.chatId(), false);
        JsonNode second = start(p.alice(), p.chatId(), false);
        assertEquals(first.get("id").asText(), second.get("id").asText());
        assertEquals("RINGING", second.get("state").asText());
        assertEquals(0, callBubbles(p.alice(), p.chatId()).size());
        assertEquals(1, published().stream().filter(e -> e.type().equals(CallEvent.INCOMING)
                && e.callId().toString().equals(first.get("id").asText())).count());
    }

    @Test
    void acceptThenHangupCompletesAndWritesBubbleOnce() throws Exception {
        Pair p = pair();
        String id = start(p.alice(), p.chatId(), false).get("id").asText();
        JsonNode accepted = ok(p.bob(), id, "accept", null);
        assertEquals("ACTIVE", accepted.get("state").asText());
        assertFalse(accepted.get("answeredAt").isNull());
        List<CallEvent> accs = published().stream().filter(e -> e.type().equals(CallEvent.ACCEPTED) && e.callId().toString().equals(id)).toList();
        assertEquals(2, accs.size());
        CallEvent acc = accs.stream().filter(e -> e.targets().get(0).userId().toString().equals(p.bob().userId())).findFirst().orElseThrow();
        assertNotNull(acc.acceptedSessionId());
        CallEvent toCaller = accs.stream().filter(e -> e.targets().get(0).userId().toString().equals(p.alice().userId())).findFirst().orElseThrow();
        assertNull(toCaller.acceptedSessionId(), "звонящему acceptedSessionId не отдаём");

        // сигналинг — только устройству собеседника
        mockMvc.perform(post("/api/calls/{id}/offer", id).header("Authorization", bearer(p.alice()))
                        .contentType(MediaType.APPLICATION_JSON).content("{\"sdp\":\"v=0\"}"))
                .andExpect(status().isNoContent());
        CallEvent offer = published().stream().filter(e -> CallEvent.SIGNAL.equals(e.type()) && "OFFER".equals(e.kind())).reduce((a, b) -> b).orElseThrow();
        assertEquals(UUID.fromString(p.bob().userId()), offer.targets().get(0).userId());
        assertEquals(acc.acceptedSessionId(), offer.targets().get(0).sessionId(), "offer — устройству, принявшему звонок");
        // answer от звонящего и offer от получателя — запрещены
        assertEquals(403, act(p.bob(), id, "offer", "{\"sdp\":\"x\"}").getResponse().getStatus());
        assertEquals(403, act(p.alice(), id, "answer", "{\"sdp\":\"x\"}").getResponse().getStatus());
        mockMvc.perform(post("/api/calls/{id}/ice", id).header("Authorization", bearer(p.bob()))
                        .contentType(MediaType.APPLICATION_JSON).content("{\"candidate\":\"cand\",\"sdpMid\":\"0\",\"sdpMLineIndex\":0}"))
                .andExpect(status().isNoContent());

        JsonNode done = ok(p.alice(), id, "hangup", null);
        assertEquals("ENDED", done.get("state").asText());
        assertEquals("COMPLETED", done.get("reason").asText());
        // повторный hangup от обоих — идемпотентно, без второго бабла/события
        assertEquals("COMPLETED", ok(p.bob(), id, "hangup", null).get("reason").asText());
        assertEquals("COMPLETED", ok(p.alice(), id, "hangup", "{}").get("reason").asText());
        assertEquals(1, countEvents(CallEvent.ENDED, id));
        // сигналинг после завершения — 409
        assertEquals(409, act(p.alice(), id, "offer", "{\"sdp\":\"x\"}").getResponse().getStatus());

        List<JsonNode> b = callBubbles(p.alice(), p.chatId());
        assertEquals(1, b.size());
        assertEquals(id, b.get(0).get("call").get("callId").asText());
        assertEquals("COMPLETED", b.get(0).get("call").get("reason").asText());
        assertTrue(b.get(0).get("body").asText().startsWith("📞 Звонок · "), b.get(0).get("body").asText());
        assertEquals(p.alice().userId(), b.get(0).get("senderId").asText());
        // бабл нельзя править
        mockMvc.perform(patch("/api/chats/{c}/messages/{m}", p.chatId(), b.get(0).get("id").asText()).header("Authorization", bearer(p.alice()))
                        .contentType(MediaType.APPLICATION_JSON).content("{\"body\":\"hack\"}"))
                .andExpect(status().isConflict());
    }

    @Test
    void declineCancelFailedAndVideoBubbles() throws Exception {
        Pair p = pair();
        // decline
        String d = start(p.alice(), p.chatId(), false).get("id").asText();
        assertEquals(403, act(p.alice(), d, "decline", null).getResponse().getStatus(), "decline — только получатель");
        JsonNode declined = ok(p.bob(), d, "decline", null);
        assertEquals("DECLINED", declined.get("reason").asText());
        assertEquals("DECLINED", ok(p.bob(), d, "decline", null).get("reason").asText());
        // cancel звонящим
        String c = start(p.alice(), p.chatId(), false).get("id").asText();
        assertEquals("CANCELLED", ok(p.alice(), c, "hangup", null).get("reason").asText());
        // ACTIVE + FAILED, камера включалась
        String f = start(p.alice(), p.chatId(), false).get("id").asText();
        ok(p.bob(), f, "accept", null);
        mockMvc.perform(post("/api/calls/{id}/video", f).header("Authorization", bearer(p.bob()))).andExpect(status().isNoContent());
        JsonNode failed = ok(p.bob(), f, "hangup", "{\"reason\":\"FAILED\"}");
        assertEquals("FAILED", failed.get("reason").asText());
        assertTrue(failed.get("video").asBoolean());
        // FAILED без ответа
        String nf = start(p.alice(), p.chatId(), false).get("id").asText();
        assertEquals("FAILED", ok(p.alice(), nf, "hangup", "{\"reason\":\"FAILED\"}").get("reason").asText());

        List<String> bodies = callBubbles(p.bob(), p.chatId()).stream().map(m -> m.get("body").asText()).toList();
        assertEquals(4, bodies.size());
        assertTrue(bodies.contains("📞 Звонок отклонён"));
        assertTrue(bodies.contains("📞 Звонок отменён"));
        assertTrue(bodies.contains("📞 Звонок не удался"));
        assertTrue(bodies.stream().anyMatch(s -> s.startsWith("📹 Видеозвонок · ")), bodies.toString());
    }

    @Test
    void ringingTimeoutMarksMissedOnce() throws Exception {
        Pair p = pair();
        String id = start(p.alice(), p.chatId(), false).get("id").asText();
        assertEquals(0, timeoutJob.run(Instant.now())); // 45 с ещё не прошло
        assertTrue(timeoutJob.run(Instant.now().plusSeconds(60)) >= 1);
        JsonNode c = json(mockMvc.perform(get("/api/calls/{id}", id).header("Authorization", bearer(p.bob()))).andReturn());
        assertEquals("ENDED", c.get("state").asText());
        assertEquals("MISSED", c.get("reason").asText());
        timeoutJob.run(Instant.now().plusSeconds(120)); // повтор не плодит баблы и события
        assertEquals(1, callBubbles(p.bob(), p.chatId()).size());
        assertEquals("📞 Пропущенный звонок", callBubbles(p.bob(), p.chatId()).get(0).get("body").asText());
        assertEquals(1, countEvents(CallEvent.ENDED, id));
        // принять уже пропущенный — 409 err_call_state
        MvcResult late = act(p.bob(), id, "accept", null);
        assertEquals(409, late.getResponse().getStatus());
        assertEquals("err_call_state", json(late).get("code").asText());
    }

    @Test
    void busyWhenAnyPartyIsInCall() throws Exception {
        Pair p = pair();
        Auth carol = register("cd");
        allowCalls(carol, "EVERYONE");
        String carolChat = direct(carol, p.bob());
        start(p.alice(), p.chatId(), false); // alice -> bob звонит
        // carol звонит занятому bob
        JsonNode busy = start(carol, carolChat, false);
        assertEquals("ENDED", busy.get("state").asText());
        assertEquals("BUSY", busy.get("reason").asText());
        // занятый звонящий: alice звонит ещё кому-то
        Auth dave = register("ce");
        allowCalls(dave, "EVERYONE");
        JsonNode busy2 = start(p.alice(), direct(p.alice(), dave), false);
        assertEquals("BUSY", busy2.get("reason").asText());
        assertEquals("📞 Пропущенный звонок", callBubbles(p.bob(), carolChat).get(0).get("body").asText());
    }

    @Test
    void concurrentAcceptsOnlyOneWins() throws Exception {
        Pair p = pair();
        Auth bob2 = secondDevice(p.bob());
        String id = start(p.alice(), p.chatId(), false).get("id").asText();
        List<Integer> codes = parallel(() -> act(p.bob(), id, "accept", null).getResponse().getStatus(),
                () -> act(bob2, id, "accept", null).getResponse().getStatus());
        assertEquals(1, codes.stream().filter(c -> c == 200).count(), codes.toString());
        assertEquals(1, codes.stream().filter(c -> c == 409).count(), codes.toString());
        // проигравшее устройство получило именно «отвечено на другом»
        MvcResult again = act(bob2, id, "accept", null);
        MvcResult again2 = act(p.bob(), id, "accept", null);
        boolean oneIsElsewhere = json(again).path("code").asText().equals("err_call_answered_elsewhere")
                || json(again2).path("code").asText().equals("err_call_answered_elsewhere");
        assertTrue(oneIsElsewhere);
    }

    @Test
    void concurrentHangupsProduceOneTransition() throws Exception {
        Pair p = pair();
        String id = start(p.alice(), p.chatId(), false).get("id").asText();
        List<Integer> codes = parallel(() -> act(p.alice(), id, "hangup", null).getResponse().getStatus(),
                () -> act(p.bob(), id, "decline", null).getResponse().getStatus(),
                () -> act(p.alice(), id, "hangup", null).getResponse().getStatus());
        assertTrue(codes.stream().allMatch(c -> c == 200), codes.toString());
        assertEquals(1, countEvents(CallEvent.ENDED, id));
        assertEquals(1, callBubbles(p.alice(), p.chatId()).size());
        // и гонка hangup с таймаутом
        String id2 = start(p.alice(), p.chatId(), false).get("id").asText();
        List<Integer> codes2 = parallel(() -> act(p.alice(), id2, "hangup", null).getResponse().getStatus(),
                () -> { timeoutJob.run(Instant.now().plusSeconds(120)); return 200; });
        assertTrue(codes2.stream().allMatch(c -> c == 200), codes2.toString());
        assertEquals(1, countEvents(CallEvent.ENDED, id2));
        assertEquals(2, callBubbles(p.alice(), p.chatId()).size());
    }

    @Test
    void historyListsMyCallsNewestFirst() throws Exception {
        Pair p = pair();
        String first = start(p.alice(), p.chatId(), false).get("id").asText();
        ok(p.alice(), first, "hangup", null);
        Thread.sleep(5);
        String second = start(p.bob(), p.chatId(), true).get("id").asText();
        ok(p.alice(), second, "accept", null);
        ok(p.bob(), second, "hangup", null);

        JsonNode page = json(mockMvc.perform(get("/api/calls").param("limit", "1").header("Authorization", bearer(p.alice())))
                .andExpect(status().isOk()).andReturn());
        assertEquals(1, page.get("items").size());
        JsonNode top = page.get("items").get(0);
        assertEquals(second, top.get("id").asText());
        assertEquals("IN", top.get("direction").asText());
        assertEquals(p.bob().userId(), top.get("peerUserId").asText());
        assertEquals(p.bob().username(), top.get("peer").get("username").asText());
        assertTrue(top.get("video").asBoolean());
        assertEquals("COMPLETED", top.get("reason").asText());
        assertTrue(top.get("durationSec").isNumber());
        assertFalse(page.get("nextCursor").isNull());
        JsonNode next = json(mockMvc.perform(get("/api/calls").param("limit", "1").param("cursor", page.get("nextCursor").asText())
                        .header("Authorization", bearer(p.alice()))).andExpect(status().isOk()).andReturn());
        assertEquals(first, next.get("items").get(0).get("id").asText());
        assertEquals("OUT", next.get("items").get(0).get("direction").asText());
        assertTrue(next.get("nextCursor").isNull());
        mockMvc.perform(get("/api/calls/active").header("Authorization", bearer(p.alice()))).andExpect(status().isNoContent());
    }

    @SafeVarargs
    private List<Integer> parallel(Callable<Integer>... tasks) throws Exception {
        ExecutorService pool = Executors.newFixedThreadPool(tasks.length);
        try {
            java.util.concurrent.CountDownLatch go = new java.util.concurrent.CountDownLatch(1);
            List<Future<Integer>> fs = new ArrayList<>();
            for (Callable<Integer> t : tasks) fs.add(pool.submit(() -> { go.await(); return t.call(); }));
            go.countDown();
            List<Integer> out = new ArrayList<>();
            for (Future<Integer> f : fs) out.add(f.get());
            return out;
        } finally {
            pool.shutdownNow();
        }
    }
}
