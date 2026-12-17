package demo.vcs;

import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.security.MessageDigest;
import java.time.Instant;
import java.util.List;
import java.util.stream.Collectors;
import static java.nio.charset.StandardCharsets.UTF_8;

/** Standalone exercise only. Never opens a PLC, message bus or database connection. */
public final class Simulator {
    // All strings are fixed literals. No request content goes into the response.
    record Device(String id, String type, String state, String mode, String position,
                  String task, String alarm, int lagSeconds) {
        String json(Instant now) {
            return """
                {"id":"%s","type":"%s","state":"%s","mode":"%s","position":"%s",
                 "task":"%s","alarm":"%s","collectedAt":"%s"}
                """.formatted(id,type,state,mode,position,task,alarm,now.minusSeconds(lagSeconds));
        }
    }

    private static final List<Device> DEVICES = List.of(
        new Device("ST01","STACKER","RUNNING","AUTO","C08-L03","SIM-101","",1),
        new Device("ST02","STACKER","ALARM","AUTO","C04-L02","SIM-102","E201",2),
        new Device("CV01","CONVEYOR","ALARM","AUTO","OUT-01","","E301",1),
        new Device("AGV01","AGV","IDLE","AUTO","P02","","",2),
        new Device("AGV02","AGV","OFFLINE","UNKNOWN","","","",600)
    );

    static HttpServer start(int port, String token) throws IOException {
        if (token == null || !token.matches("[a-fA-F0-9]{64}"))
            throw new IllegalArgumentException("Set a unique 64-hex VCS_SIM_TOKEN");
        var server = HttpServer.create(new InetSocketAddress("127.0.0.1",port), 16);
        var expected = ("Bearer "+token).getBytes(UTF_8);
        server.createContext("/", exchange -> {
            try (exchange) {
                exchange.getResponseHeaders().set("Cache-Control","no-store");
                var auth = exchange.getRequestHeaders().getFirst("Authorization");
                if (auth == null || !MessageDigest.isEqual(expected,auth.getBytes(UTF_8))) {
                    exchange.sendResponseHeaders(403,-1);
                    return;
                }
                if (!"GET".equals(exchange.getRequestMethod())) {
                    exchange.sendResponseHeaders(405,-1);
                    return;
                }
                var uri = exchange.getRequestURI();
                var path = uri.getRawPath();
                var selected = switch (path) {
                    case "/api/vcs/devices" -> DEVICES;
                    case "/api/vcs/alarms" -> DEVICES.stream().filter(d -> !d.alarm().isEmpty()).toList();
                    default -> DEVICES.stream().filter(d -> path.equals("/api/vcs/devices/"+d.id())).toList();
                };
                if (uri.getRawQuery()!=null || (selected.isEmpty() && !path.equals("/api/vcs/alarms"))) {
                    exchange.sendResponseHeaders(404,-1);
                    return;
                }
                Instant now = Instant.now();
                var rows = selected.stream().map(d -> d.json(now)).collect(Collectors.joining(","));
                var data = ("{\"simulation\":true,\"warehouse\":\"VCS-DEMO\",\"devices\":["+rows+"]}").getBytes(UTF_8);
                exchange.getResponseHeaders().set("Content-Type","application/json; charset=utf-8");
                exchange.sendResponseHeaders(200,data.length);
                exchange.getResponseBody().write(data);
            }
        });
        server.start();
        return server;
    }

    public static void main(String[] args) throws IOException {
        var server = start(Integer.parseInt(System.getenv().getOrDefault("VCS_SIM_PORT","8082")),
                           System.getenv("VCS_SIM_TOKEN"));
        System.out.println("VCS-DEMO listening on "+server.getAddress());
    }
}
