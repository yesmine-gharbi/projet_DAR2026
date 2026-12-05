package tn.carlink.tcp;

import tn.carlink.common.CarDto;
import tn.carlink.server.DataStore;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.OutputStreamWriter;
import java.io.PrintWriter;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.format.DateTimeParseException;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Serveur TCP du catalogue (sockets bruts, protocole texte décrit dans TcpProtocol).
 *
 * Fonctionnement :
 *  1. ServerSocket écoute sur le port 5000.
 *  2. accept() attend un client ; chaque connexion est confiée à un thread du pool.
 *  3. Le thread lit une ligne (= une commande), répond, et recommence jusqu'à QUIT
 *     ou la fermeture de la connexion par le client.
 *
 * Le serveur ne fait que LIRE les données : il ne modifie jamais le DataStore.
 */
public class CarCatalogTcpServer {

    private final DataStore store;
    private final int port;
    private final ExecutorService pool = Executors.newFixedThreadPool(20);
    private volatile ServerSocket serverSocket;

    public CarCatalogTcpServer(DataStore store, int port) {
        this.store = store;
        this.port = port;
    }

    /** Démarre l'écoute dans un thread dédié (non bloquant pour l'appelant). */
    public void start() throws IOException {
        serverSocket = new ServerSocket(port);
        Thread acceptor = new Thread(this::acceptLoop, "tcp-accept");
        acceptor.start();
        System.out.println("[TCP] Serveur catalogue en écoute sur le port " + port);
    }

    private void acceptLoop() {
        while (!serverSocket.isClosed()) {
            try {
                Socket client = serverSocket.accept();
                pool.submit(() -> handleClient(client));
            } catch (IOException e) {
                if (!serverSocket.isClosed()) System.err.println("[TCP] Erreur accept : " + e.getMessage());
            }
        }
    }

    public void stop() throws IOException {
        if (serverSocket != null) serverSocket.close();
        pool.shutdownNow();
    }

    private void handleClient(Socket socket) {
        String who = socket.getInetAddress().getHostAddress() + ":" + socket.getPort();
        try (Socket s = socket;
             BufferedReader in = new BufferedReader(new InputStreamReader(s.getInputStream(), StandardCharsets.UTF_8));
             PrintWriter out = new PrintWriter(new OutputStreamWriter(s.getOutputStream(), StandardCharsets.UTF_8), true)) {
            s.setSoTimeout(60_000); // ferme les connexions inactives après 60 s
            String line;
            while ((line = in.readLine()) != null) {
                line = line.trim();
                if (line.isEmpty()) continue;
                if (line.equalsIgnoreCase("QUIT")) {
                    out.println("BYE");
                    break;
                }
                List<String> response = process(line);
                for (String r : response) out.println(r);
                System.out.println("[TCP] " + who + "  > " + line + "   < " + response.get(0)
                        + (response.size() > 2 ? " (" + (response.size() - 2) + " lignes)" : ""));
            }
        } catch (IOException e) {
            System.err.println("[TCP] Connexion " + who + " interrompue : " + e.getMessage());
        }
    }

    /** Traite une commande et renvoie toutes les lignes de la réponse (en-tête compris). */
    List<String> process(String line) {
        String[] parts = line.split("\\|", -1);
        String cmd = parts[0].trim().toUpperCase();
        try {
            switch (cmd) {
                case "PING":
                    return ok(List.of("PONG|" + LocalTime.now().truncatedTo(ChronoUnit.SECONDS)));
                case "HELP":
                    return ok(List.of("PING", "LIST", "GET|id", "SEARCH|texte",
                            "FILTER|texte|marque|prixMin|prixMax|dispo(0/1)|début|fin",
                            "AVAILABLE|AAAA-MM-JJ|AAAA-MM-JJ", "BRANDS", "QUIT"));
                case "LIST":
                    return cars(store.listCars());
                case "GET": {
                    int id = Integer.parseInt(arg(parts, 1));
                    CarDto c = store.getCar(id);
                    if (c == null) return err("Voiture " + id + " introuvable");
                    return cars(List.of(c));
                }
                case "SEARCH":
                    return cars(store.searchCars(arg(parts, 1)));
                case "FILTER": {
                    LocalDate start = date(arg(parts, 6));
                    LocalDate end = date(arg(parts, 7));
                    if (start != null && end != null && end.isBefore(start))
                        return err("La date de fin précède la date de début");
                    return cars(store.filterCars(arg(parts, 1), arg(parts, 2), number(arg(parts, 3)),
                            number(arg(parts, 4)), "1".equals(arg(parts, 5)), start, end));
                }
                case "AVAILABLE": {
                    LocalDate start = LocalDate.parse(arg(parts, 1));
                    LocalDate end = LocalDate.parse(arg(parts, 2));
                    if (end.isBefore(start)) return err("La date de fin précède la date de début");
                    return cars(store.availableBetween(start, end));
                }
                case "BRANDS": {
                    List<String> lines = new ArrayList<>();
                    for (String b : store.brands()) lines.add("BRAND|" + b);
                    return ok(lines);
                }
                default:
                    return err("Commande inconnue : " + cmd + " (tapez HELP)");
            }
        } catch (NumberFormatException e) {
            return err("Nombre invalide dans la commande");
        } catch (DateTimeParseException e) {
            return err("Date invalide, format attendu AAAA-MM-JJ");
        }
    }

    private static String arg(String[] parts, int i) {
        return i < parts.length ? parts[i].trim() : "";
    }

    private static LocalDate date(String s) {
        return s.isEmpty() ? null : LocalDate.parse(s);
    }

    private static Double number(String s) {
        return s.isEmpty() ? null : Double.valueOf(s.replace(',', '.'));
    }

    private static List<String> cars(List<CarDto> list) {
        List<String> lines = new ArrayList<>();
        for (CarDto c : list) lines.add(TcpProtocol.encodeCar(c));
        return ok(lines);
    }

    private static List<String> ok(List<String> lines) {
        List<String> out = new ArrayList<>();
        out.add(TcpProtocol.OK + TcpProtocol.SEP + lines.size());
        out.addAll(lines);
        out.add(TcpProtocol.END);
        return out;
    }

    private static List<String> err(String message) {
        return List.of(TcpProtocol.ERR + TcpProtocol.SEP + message);
    }

    /** Lancement autonome (sans RMI). Pour la démo, préférez tn.carlink.server.CarLinkServerMain. */
    public static void main(String[] args) throws IOException {
        int port = Integer.getInteger("carlink.tcp.port", TcpProtocol.DEFAULT_PORT);
        DataStore store = new DataStore(System.getProperty("carlink.data.dir", "data"));
        new CarCatalogTcpServer(store, port).start();
        System.out.println("[TCP] Mode autonome : le serveur RMI n'est pas démarré dans ce processus.");
    }
}
