package tn.carlink.tcp;

import tn.carlink.common.CarDto;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.OutputStreamWriter;
import java.io.PrintWriter;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Scanner;

/**
 * Client TCP du catalogue.
 *
 * Chaque appel ouvre une connexion (Socket), envoie UNE ligne de commande,
 * lit la réponse jusqu'au marqueur END (ou une ligne ERR), puis ferme la connexion.
 *
 * La méthode main() offre une console interactive pour tester le protocole
 * à la main, comme avec telnet.
 */
public class CarCatalogTcpClient {

    private final String host;
    private final int port;

    public CarCatalogTcpClient(String host, int port) {
        this.host = host;
        this.port = port;
    }

    /** Réponse brute du serveur, conservée telle quelle pour l'affichage pédagogique. */
    public static class TcpResponse {
        public final String request;
        public final List<String> lines;
        public final boolean ok;
        public final String error;
        public final long durationMs;
        public final int localPort;     // port éphémère choisi par le système côté client
        public final int bytesSent;
        public final int bytesReceived;

        TcpResponse(String request, List<String> lines, long durationMs, int localPort, int bytesSent, int bytesReceived) {
            this.request = request;
            this.lines = lines;
            this.durationMs = durationMs;
            this.localPort = localPort;
            this.bytesSent = bytesSent;
            this.bytesReceived = bytesReceived;
            String first = lines.isEmpty() ? "ERR|Réponse vide" : lines.get(0);
            this.ok = first.startsWith(TcpProtocol.OK + TcpProtocol.SEP);
            this.error = ok ? null : (first.startsWith("ERR|") ? first.substring(4) : first);
        }

        /** Lignes de données (sans l'en-tête OK|n ni END). */
        public List<String> data() {
            if (!ok || lines.size() < 2) return List.of();
            return lines.subList(1, lines.size() - 1);
        }

        public List<CarDto> cars() {
            List<CarDto> list = new ArrayList<>();
            for (String l : data()) if (l.startsWith("CAR|")) list.add(TcpProtocol.decodeCar(l));
            return list;
        }
    }

    /** Envoie une commande brute et lit toute la réponse. */
    public TcpResponse send(String command) throws IOException {
        long t0 = System.nanoTime();
        try (Socket socket = new Socket()) {
            socket.connect(new InetSocketAddress(host, port), 2000);
            socket.setSoTimeout(5000);
            PrintWriter out = new PrintWriter(new OutputStreamWriter(socket.getOutputStream(), StandardCharsets.UTF_8), true);
            BufferedReader in = new BufferedReader(new InputStreamReader(socket.getInputStream(), StandardCharsets.UTF_8));

            out.println(command);                       // 1) envoi de la requête (une ligne)
            List<String> lines = new ArrayList<>();
            int received = 0;
            String line;
            while ((line = in.readLine()) != null) {    // 2) lecture ligne par ligne
                lines.add(line);
                received += line.getBytes(StandardCharsets.UTF_8).length + 1;
                if (line.equals(TcpProtocol.END) || line.startsWith(TcpProtocol.ERR + TcpProtocol.SEP)) break;
            }
            out.println("QUIT");                        // 3) fin de dialogue propre
            int sent = command.getBytes(StandardCharsets.UTF_8).length + 1;
            long ms = (System.nanoTime() - t0) / 1_000_000;
            return new TcpResponse(command, lines, ms, socket.getLocalPort(), sent, received);
        }
    }

    // ---- Méthodes pratiques ----

    public List<CarDto> listCars() throws IOException {
        return send("LIST").cars();
    }

    public CarDto getCar(int id) throws IOException {
        List<CarDto> l = send("GET|" + id).cars();
        return l.isEmpty() ? null : l.get(0);
    }

    public List<CarDto> search(String text) throws IOException {
        return send("SEARCH|" + clean(text)).cars();
    }

    public List<CarDto> available(LocalDate start, LocalDate end) throws IOException {
        return send("AVAILABLE|" + start + "|" + end).cars();
    }

    /** Construit une commande FILTER à partir des critères (vides = ignorés). */
    public static String filterCommand(String text, String brand, String min, String max, boolean availableOnly,
                                       String start, String end) {
        return String.join("|", "FILTER", clean(text), clean(brand), clean(min), clean(max),
                availableOnly ? "1" : "0", clean(start), clean(end));
    }

    public static String clean(String s) {
        return s == null ? "" : s.replace('|', ' ').replace('\n', ' ').replace('\r', ' ').trim();
    }

    /** Console interactive : tapez des commandes du protocole (HELP, LIST, GET|3...). */
    public static void main(String[] args) {
        String host = System.getProperty("carlink.tcp.host", "localhost");
        int port = Integer.getInteger("carlink.tcp.port", TcpProtocol.DEFAULT_PORT);
        CarCatalogTcpClient client = new CarCatalogTcpClient(host, port);
        System.out.println("Client TCP CarLink connecté à " + host + ":" + port);
        System.out.println("Tapez une commande (HELP pour l'aide, EXIT pour quitter).");
        Scanner sc = new Scanner(System.in, StandardCharsets.UTF_8);
        while (true) {
            System.out.print("tcp> ");
            if (!sc.hasNextLine()) break;
            String cmd = sc.nextLine().trim();
            if (cmd.equalsIgnoreCase("EXIT")) break;
            if (cmd.isEmpty()) continue;
            try {
                TcpResponse r = client.send(cmd);
                System.out.println("  envoyé  : " + r.request + "   (port client " + r.localPort + ")");
                for (String l : r.lines) System.out.println("  reçu    : " + l);
                System.out.println("  durée   : " + r.durationMs + " ms, " + r.bytesReceived + " octets reçus");
            } catch (IOException e) {
                System.out.println("  Erreur réseau : " + e.getMessage() + " (le serveur TCP est-il démarré ?)");
            }
        }
    }
}
