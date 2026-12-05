package tn.carlink.web;

import java.time.LocalTime;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * Trace d'un échange réparti (TCP ou RMI) effectué par la passerelle web.
 * Elle est renvoyée au navigateur pour rendre visible ce qui circule sur le réseau.
 */
public class Trace {
    long seq;
    final String channel;      // "TCP" ou "RMI"
    final String operation;    // ex. FILTER ou reserve
    final String target;       // ex. localhost:5000
    final String request;      // ligne envoyée (TCP) ou appel de méthode (RMI)
    final List<String> response = new ArrayList<>();
    boolean ok = true;
    long durationMs;
    String httpPath = "";
    final String time = LocalTime.now().truncatedTo(ChronoUnit.SECONDS).toString();
    final Map<String, Object> details = new java.util.LinkedHashMap<>();

    Trace(String channel, String operation, String target, String request) {
        this.channel = channel;
        this.operation = operation;
        this.target = target;
        this.request = request;
    }

    Map<String, Object> toJson() {
        return Json.obj("seq", seq, "channel", channel, "operation", operation, "target", target,
                "request", request, "response", response, "ok", ok, "durationMs", durationMs,
                "time", time, "httpPath", httpPath, "details", details);
    }
}
