package demo.vcs;

import java.net.URI;
import java.net.http.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class SimulatorTest {
    @Test void authenticatedReadOnly() throws Exception {
        String token = "a".repeat(64);
        var server = Simulator.start(0, token);
        try {
            var url = "http://127.0.0.1:" + server.getAddress().getPort() + "/api/vcs/";
            var client = HttpClient.newHttpClient();
            var request = HttpRequest.newBuilder(URI.create(url+"devices"));
            var body = HttpResponse.BodyHandlers.ofString();
            assertEquals(403, client.send(request.GET().build(), body).statusCode());
            request.header("Authorization", "Bearer "+token);
            var ok = client.send(request.GET().build(), body);
            assertEquals(200, ok.statusCode());
            assertTrue(ok.body().contains("VCS-DEMO"));
            assertTrue(ok.body().contains("ST01"));
            assertEquals(405, client.send(request.POST(HttpRequest.BodyPublishers.noBody()).build(), body).statusCode());
            for (String path : new String[]{"devices/ST99","reset","devices?warehouse=X"})
                assertEquals(404, client.send(request.uri(URI.create(url+path)).GET().build(), body).statusCode());
            assertFalse(client.send(request.uri(URI.create(url+"alarms")).GET().build(),body).body().contains("ST01"));
        } finally {
            server.stop(0);
        }
    }
}
