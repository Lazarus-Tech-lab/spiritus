package ru.spiritus.notification.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;
import ru.spiritus.notification.port.out.LastSeenWriter;

import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.mock;

/** #313 (P0 #3): SSE отправляется в полосах — не в потоке вызывающего (консьюмера), по порядку, JSON один раз. */
class EventStreamLanesTest {
    @Test
    void sendsInLaneInOrderWithJsonSerializedOnce() throws Exception {
        List<String> got = new CopyOnWriteArrayList<>();
        List<String> threads = new CopyOnWriteArrayList<>();
        CountDownLatch done = new CountDownLatch(20);
        EventStreamService service = new EventStreamService(mock(LastSeenWriter.class), 4, new ObjectMapper()) {
            @Override
            void sendNow(UUID userId, SseEmitter emitter, String eventName, Object payload) {
                got.add(eventName + ":" + payload);
                threads.add(Thread.currentThread().getName());
                done.countDown();
            }
        };
        UUID user = UUID.randomUUID();
        service.subscribe(user);
        String caller = Thread.currentThread().getName();
        for (int i = 0; i < 20; i++) service.publish(user, "e" + i, Map.of("n", i));
        assertTrue(done.await(5, TimeUnit.SECONDS));
        for (int i = 0; i < 20; i++) assertEquals("e" + i + ":{\"n\":" + i + "}", got.get(i)); // порядок и JSON-строка
        assertTrue(threads.stream().allMatch(t -> t.startsWith("sse-lane-") && !t.equals(caller)));
        service.shutdownLanes();
    }
}
