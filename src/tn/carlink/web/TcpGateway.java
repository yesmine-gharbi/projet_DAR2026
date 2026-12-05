package tn.carlink.web;

import tn.carlink.tcp.CarCatalogTcpClient;

import java.io.IOException;

/** Côté passerelle web : appelle le serveur TCP et enregistre la trace de chaque échange. */
public class TcpGateway {
    private final CarCatalogTcpClient client;
    private final String target;
    private final TraceLog log;

    public TcpGateway(String host, int port, TraceLog log) {
        this.client = new CarCatalogTcpClient(host, port);
        this.target = host + ":" + port;
        this.log = log;
    }

    public Outcome<CarCatalogTcpClient.TcpResponse> send(String command, String httpPath, boolean record) {
        String op = command.split("\\|", 2)[0].toUpperCase();
        Trace t = new Trace("TCP", op, target, command);
        t.httpPath = httpPath;
        long t0 = System.nanoTime();
        try {
            CarCatalogTcpClient.TcpResponse r = client.send(command);
            t.durationMs = r.durationMs;
            t.response.addAll(r.lines);
            t.ok = r.ok;
            t.details.put("Port client (éphémère)", r.localPort);
            t.details.put("Octets envoyés", r.bytesSent);
            t.details.put("Octets reçus", r.bytesReceived);
            t.details.put("Lignes reçues", r.lines.size());
            if (record) log.add(t);
            return new Outcome<>(r, r.ok ? null : r.error, t, false, false);
        } catch (IOException e) {
            t.durationMs = (System.nanoTime() - t0) / 1_000_000;
            t.ok = false;
            t.response.add("Connexion impossible : " + e.getMessage());
            if (record) log.add(t);
            return new Outcome<>(null, "Le serveur TCP du catalogue ne répond pas (" + target
                    + "). Démarrez CarLinkServerMain.", t, false, true);
        }
    }
}
