package tn.carlink.web;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import tn.carlink.common.CarDto;
import tn.carlink.common.CarLinkRemote;
import tn.carlink.common.ReservationDto;
import tn.carlink.common.SessionDto;
import tn.carlink.common.StatsDto;
import tn.carlink.common.UserDto;
import tn.carlink.rmi.RmiServerMain;
import tn.carlink.tcp.CarCatalogTcpClient;
import tn.carlink.tcp.TcpProtocol;

import java.io.IOException;
import java.io.OutputStream;
import java.lang.reflect.Method;
import java.net.InetSocketAddress;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;

/**
 * POINT D'ENTRÉE N°2 — serveur web (passerelle HTTP) de CarLink.
 *
 * Le navigateur ne parle qu'en HTTP. Ce serveur traduit chaque requête HTTP en :
 *   - une commande texte envoyée au serveur TCP (consultation du catalogue), ou
 *   - un appel de méthode distante RMI (comptes, réservations, administration).
 *
 * Chaque échange réparti est enregistré dans un journal (TraceLog) et renvoyé au
 * navigateur dans le champ "trace" : l'interface peut ainsi montrer exactement
 * ce qui a circulé sur le réseau.
 *
 * Port par défaut : 8080 (modifiable avec -Dcarlink.http.port=...).
 */
public class CarLinkWebServer {

    private static final String COOKIE = "CARLINK_SESSION";

    private final TraceLog traceLog = new TraceLog();
    private final TcpGateway tcp;
    private final RmiGateway rmi;
    private final Path webRoot;
    /** Cache local jeton RMI → utilisateur, pour afficher le nom sans appel réseau. */
    private final Map<String, UserDto> sessions = new ConcurrentHashMap<>();

    public CarLinkWebServer(String tcpHost, int tcpPort, String rmiHost, int rmiPort, Path webRoot) {
        this.tcp = new TcpGateway(tcpHost, tcpPort, traceLog);
        this.rmi = new RmiGateway(rmiHost, rmiPort, traceLog);
        this.webRoot = webRoot.toAbsolutePath().normalize();
    }

    public static void main(String[] args) throws IOException {
        int httpPort = Integer.getInteger("carlink.http.port", 8080);
        int tcpPort = Integer.getInteger("carlink.tcp.port", TcpProtocol.DEFAULT_PORT);
        int rmiPort = Integer.getInteger("carlink.rmi.port", RmiServerMain.DEFAULT_REGISTRY_PORT);
        String host = System.getProperty("carlink.server.host", "localhost");
        Path web = Paths.get(System.getProperty("carlink.web.dir", "web"));
        if (!Files.exists(web.resolve("index.html"))) {
            System.err.println("Dossier web introuvable : " + web.toAbsolutePath()
                    + "\nLe répertoire de travail doit être la racine du projet CarLink.");
            System.exit(1);
        }
        CarLinkWebServer app = new CarLinkWebServer(host, tcpPort, host, rmiPort, web);
        HttpServer server = HttpServer.create(new InetSocketAddress(httpPort), 0);
        server.createContext("/", app::handle);
        server.setExecutor(Executors.newFixedThreadPool(32));
        server.start();
        System.out.println("=== CarLink — serveur web ===");
        System.out.println("Ouvrez http://localhost:" + httpPort + " dans votre navigateur.");
        System.out.println("Passerelle vers TCP " + host + ":" + tcpPort + " et RMI " + host + ":" + rmiPort);
    }

    // =====================================================================
    //  Routage
    // =====================================================================

    private void handle(HttpExchange x) {
        try {
            String path = x.getRequestURI().getPath();
            if (path.startsWith("/api/")) {
                Request req = new Request(x);
                route(req);
            } else {
                serveStatic(x, path);
            }
        } catch (Exception e) {
            e.printStackTrace();
            try {
                sendJson(x, 500, Json.obj("ok", false, "error", "Erreur interne : " + e.getMessage()));
            } catch (IOException ignored) {
                // la connexion est déjà fermée
            }
        } finally {
            x.close();
        }
    }

    private void route(Request r) throws IOException {
        String p = r.path;
        boolean post = r.method.equals("POST");
        switch (p) {
            // ----- Divers -----
            case "/api/status": status(r); return;
            case "/api/me": me(r); return;
            case "/api/monitor": monitor(r); return;
            case "/api/monitor/clear": traceLog.clear(); reply(r, true, null, null, null); return;
            case "/api/rmi/interface": rmiInterface(r); return;
            // ----- TCP : catalogue -----
            case "/api/cars": cars(r); return;
            case "/api/car": car(r); return;
            case "/api/brands": brands(r); return;
            case "/api/tcp/raw": if (post) { tcpRaw(r); return; } break;
            // ----- RMI : comptes et réservations -----
            case "/api/register": if (post) { register(r); return; } break;
            case "/api/login": if (post) { login(r); return; } break;
            case "/api/logout": if (post) { logout(r); return; } break;
            case "/api/reservations": if (post) reserve(r); else myReservations(r); return;
            case "/api/reservations/cancel": if (post) { cancel(r); return; } break;
            // ----- RMI : administration -----
            case "/api/admin/stats": adminStats(r); return;
            case "/api/admin/reservations": adminReservations(r); return;
            case "/api/admin/users": adminUsers(r); return;
            case "/api/admin/cars/save": if (post) { adminSaveCar(r); return; } break;
            case "/api/admin/cars/active": if (post) { adminSetActive(r); return; } break;
            // ----- Démonstrations -----
            case "/api/demo/concurrency": if (post) { demoConcurrency(r); return; } break;
            case "/api/demo/shared": if (post) { demoShared(r); return; } break;
            default: break;
        }
        sendJson(r.x, 404, Json.obj("ok", false, "error", "Route inconnue : " + r.method + " " + p));
    }

    // =====================================================================
    //  Statut, session, moniteur
    // =====================================================================

    private void status(Request r) throws IOException {
        Outcome<CarCatalogTcpClient.TcpResponse> t = tcp.send("PING", r.path, false);
        Outcome<String> m = rmi.call("ping", "String ping()", "ping()", r.path, false, CarLinkRemote::ping);
        reply(r, true, Json.obj(
                "tcp", Json.obj("online", t.ok(), "ms", t.trace.durationMs, "target", t.trace.target),
                "rmi", Json.obj("online", m.ok(), "ms", m.trace.durationMs, "target", m.trace.target),
                "counters", traceLog.counters()), null, null);
    }

    private void me(Request r) throws IOException {
        UserDto u = currentUser(r);
        reply(r, true, u == null ? null : userJson(u), null, null);
    }

    private void monitor(Request r) throws IOException {
        long after = r.longParam("after", 0);
        reply(r, true, Json.obj("entries", traceLog.after(after), "counters", traceLog.counters()), null, null);
    }

    /** Liste les méthodes de l'interface distante par réflexion Java (aucun appel réseau). */
    private void rmiInterface(Request r) throws IOException {
        List<Object> methods = new ArrayList<>();
        Method[] all = CarLinkRemote.class.getDeclaredMethods();
        Arrays.sort(all, (a, b) -> a.getName().compareTo(b.getName()));
        for (Method m : all) {
            List<String> params = new ArrayList<>();
            for (Class<?> c : m.getParameterTypes()) params.add(c.getSimpleName());
            List<String> ex = new ArrayList<>();
            for (Class<?> c : m.getExceptionTypes()) ex.add(c.getSimpleName());
            String ret = m.getGenericReturnType().getTypeName().replaceAll("[a-z]+\\.", "");
            methods.add(Json.obj("name", m.getName(), "returns", ret, "params", params, "throws", ex));
        }
        reply(r, true, Json.obj("interface", CarLinkRemote.class.getName(),
                "service", CarLinkRemote.SERVICE_NAME, "methods", methods), null, null);
    }

    // =====================================================================
    //  Catalogue — TCP
    // =====================================================================

    private void cars(Request r) throws IOException {
        String start = r.param("start");
        String end = r.param("end");
        if (!start.isEmpty() && end.isEmpty()) end = start;
        String cmd = CarCatalogTcpClient.filterCommand(r.param("q"), r.param("brand"), r.param("min"),
                r.param("max"), "1".equals(r.param("available")), start, end);
        Outcome<CarCatalogTcpClient.TcpResponse> o = tcp.send(cmd, r.path, true);
        replyCars(r, o);
    }

    private void car(Request r) throws IOException {
        Outcome<CarCatalogTcpClient.TcpResponse> o = tcp.send("GET|" + r.longParam("id", 0), r.path, true);
        if (!o.ok()) { replyError(r, o); return; }
        List<CarDto> l = o.value.cars();
        reply(r, true, l.isEmpty() ? null : carJson(l.get(0)), null, o.trace);
    }

    private void brands(Request r) throws IOException {
        Outcome<CarCatalogTcpClient.TcpResponse> o = tcp.send("BRANDS", r.path, true);
        if (!o.ok()) { replyError(r, o); return; }
        List<String> brands = new ArrayList<>();
        for (String l : o.value.data()) if (l.startsWith("BRAND|")) brands.add(l.substring(6));
        reply(r, true, brands, null, o.trace);
    }

    /** Console TCP : transmet telle quelle une commande saisie dans l'interface. */
    private void tcpRaw(Request r) throws IOException {
        String cmd = r.param("command").replace('\n', ' ').replace('\r', ' ').trim();
        if (cmd.isEmpty()) { reply(r, false, null, "Saisissez une commande, par exemple HELP.", null); return; }
        if (cmd.length() > 300) cmd = cmd.substring(0, 300);
        Outcome<CarCatalogTcpClient.TcpResponse> o = tcp.send(cmd, r.path, true);
        reply(r, o.trace.ok, o.value == null ? null : o.value.lines, o.error, o.trace);
    }

    private void replyCars(Request r, Outcome<CarCatalogTcpClient.TcpResponse> o) throws IOException {
        if (!o.ok()) { replyError(r, o); return; }
        List<Object> list = new ArrayList<>();
        for (CarDto c : o.value.cars()) list.add(carJson(c));
        reply(r, true, list, null, o.trace);
    }

    // =====================================================================
    //  Comptes — RMI
    // =====================================================================

    private void register(Request r) throws IOException {
        String name = r.param("fullName"), email = r.param("email"), phone = r.param("phone"), pw = r.param("password");
        if (!pw.equals(r.param("confirm"))) {
            reply(r, false, null, "Les deux mots de passe ne correspondent pas.", null);
            return;
        }
        Outcome<UserDto> o = rmi.call("register", "UserDto register(String, String, String, String)",
                "register(\"" + name + "\", \"" + email + "\", \"" + phone + "\", \"••••••\")", r.path, true,
                remote -> remote.register(name, email, phone, pw));
        if (!o.ok()) { replyError(r, o); return; }
        reply(r, true, userJson(o.value), null, o.trace);
    }

    private void login(Request r) throws IOException {
        String email = r.param("email"), pw = r.param("password");
        Outcome<SessionDto> o = rmi.call("login", "SessionDto login(String, String)",
                "login(\"" + email + "\", \"••••••\")", r.path, true, remote -> remote.login(email, pw));
        if (!o.ok()) { replyError(r, o); return; }
        sessions.put(o.value.getToken(), o.value.getUser());
        r.x.getResponseHeaders().add("Set-Cookie", COOKIE + "=" + o.value.getToken() + "; Path=/; HttpOnly; SameSite=Lax");
        reply(r, true, userJson(o.value.getUser()), null, o.trace);
    }

    private void logout(Request r) throws IOException {
        String token = r.cookie(COOKIE);
        Outcome<Object> o = rmi.call("logout", "void logout(String)", "logout(" + shortToken(token) + ")", r.path, true,
                remote -> { remote.logout(token); return null; });
        if (token != null) sessions.remove(token);
        r.x.getResponseHeaders().add("Set-Cookie", COOKIE + "=; Path=/; Max-Age=0");
        reply(r, true, null, null, o.trace);
    }

    // =====================================================================
    //  Réservations — RMI
    // =====================================================================

    private void reserve(Request r) throws IOException {
        String token = requireToken(r);
        if (token == null) return;
        int carId = (int) r.longParam("carId", 0);
        LocalDate start, end;
        try {
            start = LocalDate.parse(r.param("start"));
            end = LocalDate.parse(r.param("end"));
        } catch (DateTimeParseException e) {
            reply(r, false, null, "Choisissez une date de début et une date de fin.", null);
            return;
        }
        Outcome<ReservationDto> o = rmi.call("reserve", "ReservationDto reserve(String, int, LocalDate, LocalDate)",
                "reserve(" + shortToken(token) + ", " + carId + ", LocalDate.of(" + start + "), LocalDate.of(" + end + "))",
                r.path, true, remote -> remote.reserve(token, carId, start, end));
        if (!o.ok()) { replyError(r, o); return; }
        reply(r, true, reservationJson(o.value), null, o.trace);
    }

    private void myReservations(Request r) throws IOException {
        String token = requireToken(r);
        if (token == null) return;
        Outcome<List<ReservationDto>> o = rmi.call("myReservations", "List<ReservationDto> myReservations(String)",
                "myReservations(" + shortToken(token) + ")", r.path, true, remote -> remote.myReservations(token));
        if (!o.ok()) { replyError(r, o); return; }
        replyList(r, o);
    }

    private void cancel(Request r) throws IOException {
        String token = requireToken(r);
        if (token == null) return;
        int id = (int) r.longParam("id", 0);
        Outcome<ReservationDto> o = rmi.call("cancelReservation", "ReservationDto cancelReservation(String, int)",
                "cancelReservation(" + shortToken(token) + ", " + id + ")", r.path, true,
                remote -> remote.cancelReservation(token, id));
        if (!o.ok()) { replyError(r, o); return; }
        reply(r, true, reservationJson(o.value), null, o.trace);
    }

    // =====================================================================
    //  Administration — RMI
    // =====================================================================

    private void adminStats(Request r) throws IOException {
        String token = requireToken(r);
        if (token == null) return;
        Outcome<StatsDto> o = rmi.call("statistics", "StatsDto statistics(String)",
                "statistics(" + shortToken(token) + ")", r.path, true, remote -> remote.statistics(token));
        if (!o.ok()) { replyError(r, o); return; }
        StatsDto s = o.value;
        List<Object> byCar = new ArrayList<>();
        s.getReservationsByCar().forEach((k, v) -> byCar.add(Json.obj("car", k, "count", v)));
        reply(r, true, Json.obj("totalCars", s.getTotalCars(), "activeCars", s.getActiveCars(),
                "totalReservations", s.getTotalReservations(), "confirmedReservations", s.getConfirmedReservations(),
                "clients", s.getClients(), "revenue", s.getRevenue(), "byCar", byCar), null, o.trace);
    }

    private void adminReservations(Request r) throws IOException {
        String token = requireToken(r);
        if (token == null) return;
        Outcome<List<ReservationDto>> o = rmi.call("allReservations", "List<ReservationDto> allReservations(String)",
                "allReservations(" + shortToken(token) + ")", r.path, true, remote -> remote.allReservations(token));
        if (!o.ok()) { replyError(r, o); return; }
        replyList(r, o);
    }

    private void adminUsers(Request r) throws IOException {
        String token = requireToken(r);
        if (token == null) return;
        Outcome<List<UserDto>> o = rmi.call("allUsers", "List<UserDto> allUsers(String)",
                "allUsers(" + shortToken(token) + ")", r.path, true, remote -> remote.allUsers(token));
        if (!o.ok()) { replyError(r, o); return; }
        List<Object> list = new ArrayList<>();
        for (UserDto u : o.value) list.add(userJson(u));
        reply(r, true, list, null, o.trace);
    }

    private void adminSaveCar(Request r) throws IOException {
        String token = requireToken(r);
        if (token == null) return;
        CarDto c = new CarDto();
        try {
            c.setId((int) r.longParam("id", 0));
            c.setBrand(r.param("brand"));
            c.setModel(r.param("model"));
            c.setYear(Integer.parseInt(r.param("year")));
            c.setCategory(r.param("category"));
            c.setSeats(Integer.parseInt(r.param("seats")));
            c.setTransmission(r.param("transmission"));
            c.setFuel(r.param("fuel"));
            c.setPricePerDay(Double.parseDouble(r.param("pricePerDay").replace(',', '.')));
            c.setColor(r.param("color").isEmpty() ? "#5E6670" : r.param("color"));
            c.setDescription(r.param("description"));
        } catch (NumberFormatException e) {
            reply(r, false, null, "Vérifiez l'année, le nombre de places et le prix : ce doivent être des nombres.", null);
            return;
        }
        boolean isNew = c.getId() == 0;
        Outcome<CarDto> o = isNew
                ? rmi.call("addCar", "CarDto addCar(String, CarDto)",
                    "addCar(" + shortToken(token) + ", new CarDto(\"" + c.getBrand() + "\", \"" + c.getModel() + "\", …))",
                    r.path, true, remote -> remote.addCar(token, c))
                : rmi.call("updateCar", "CarDto updateCar(String, CarDto)",
                    "updateCar(" + shortToken(token) + ", CarDto{id=" + c.getId() + ", …})",
                    r.path, true, remote -> remote.updateCar(token, c));
        if (!o.ok()) { replyError(r, o); return; }
        reply(r, true, carJson(o.value), null, o.trace);
    }

    private void adminSetActive(Request r) throws IOException {
        String token = requireToken(r);
        if (token == null) return;
        int id = (int) r.longParam("id", 0);
        boolean active = "1".equals(r.param("active")) || "true".equals(r.param("active"));
        Outcome<CarDto> o = rmi.call("setCarActive", "CarDto setCarActive(String, int, boolean)",
                "setCarActive(" + shortToken(token) + ", " + id + ", " + active + ")", r.path, true,
                remote -> remote.setCarActive(token, id, active));
        if (!o.ok()) { replyError(r, o); return; }
        reply(r, true, carJson(o.value), null, o.trace);
    }

    // =====================================================================
    //  Démonstrations en direct
    // =====================================================================

    /**
     * N threads appellent reserve() au même instant sur la même voiture et la même période.
     * Une seule réservation doit réussir. Elle est ensuite annulée pour garder les données propres.
     */
    private void demoConcurrency(Request r) throws IOException {
        String token = requireToken(r);
        if (token == null) return;
        int carId = (int) r.longParam("carId", 1);
        int threads = (int) Math.max(2, Math.min(20, r.longParam("threads", 10)));
        LocalDate start = LocalDate.now().plusDays(200 + (long) (Math.random() * 300));
        LocalDate end = start.plusDays(2);

        CountDownLatch go = new CountDownLatch(1);
        List<Map<String, Object>> results = Collections.synchronizedList(new ArrayList<>());
        List<Integer> created = Collections.synchronizedList(new ArrayList<>());
        List<Thread> list = new ArrayList<>();
        for (int i = 1; i <= threads; i++) {
            final int n = i;
            Thread t = new Thread(() -> {
                try {
                    go.await();
                } catch (InterruptedException e) {
                    return;
                }
                Outcome<ReservationDto> o = rmi.call("reserve", "ReservationDto reserve(String, int, LocalDate, LocalDate)",
                        "[thread " + n + "] reserve(" + shortToken(token) + ", " + carId + ", " + start + ", " + end + ")",
                        r.path, true, remote -> remote.reserve(token, carId, start, end));
                if (o.ok()) created.add(o.value.getId());
                results.add(Json.obj("thread", n, "ok", o.ok(),
                        "message", o.ok() ? "Réservation #" + o.value.getId() + " acceptée" : o.error,
                        "ms", o.trace.durationMs));
            }, "demo-" + i);
            list.add(t);
            t.start();
        }
        go.countDown();
        for (Thread t : list) {
            try {
                t.join(10_000);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        }
        for (Integer id : created) {
            rmi.call("cancelReservation", "ReservationDto cancelReservation(String, int)",
                    "cancelReservation(" + shortToken(token) + ", " + id + ")  // nettoyage", r.path, true,
                    remote -> remote.cancelReservation(token, id));
        }
        results.sort((a, b) -> Integer.compare((Integer) a.get("thread"), (Integer) b.get("thread")));
        reply(r, true, Json.obj("threads", threads, "carId", carId, "start", start.toString(), "end", end.toString(),
                "accepted", created.size(), "results", results), null, null);
    }

    /** Preuve du partage : TCP avant / RMI reserve / TCP après / RMI cancel / TCP final. */
    private void demoShared(Request r) throws IOException {
        String token = requireToken(r);
        if (token == null) return;
        int carId = (int) r.longParam("carId", 3);
        LocalDate start = LocalDate.now().plusDays(150 + (long) (Math.random() * 300));
        LocalDate end = start.plusDays(2);
        String cmd = "AVAILABLE|" + start + "|" + end;
        List<Object> steps = new ArrayList<>();

        Outcome<CarCatalogTcpClient.TcpResponse> t1 = tcp.send(cmd, r.path, true);
        if (!t1.ok()) { replyError(r, t1); return; }
        steps.add(step("TCP", "Le catalogue liste les voitures libres sur la période", t1.trace,
                containsCar(t1.value, carId)));

        Outcome<ReservationDto> res = rmi.call("reserve", "ReservationDto reserve(String, int, LocalDate, LocalDate)",
                "reserve(" + shortToken(token) + ", " + carId + ", " + start + ", " + end + ")", r.path, true,
                remote -> remote.reserve(token, carId, start, end));
        if (!res.ok()) { replyError(r, res); return; }
        steps.add(step("RMI", "Réservation de la voiture par un appel distant", res.trace, null));

        Outcome<CarCatalogTcpClient.TcpResponse> t2 = tcp.send(cmd, r.path, true);
        steps.add(step("TCP", "Le catalogue est interrogé à nouveau", t2.trace,
                t2.ok() ? containsCar(t2.value, carId) : null));

        Outcome<ReservationDto> c = rmi.call("cancelReservation", "ReservationDto cancelReservation(String, int)",
                "cancelReservation(" + shortToken(token) + ", " + res.value.getId() + ")", r.path, true,
                remote -> remote.cancelReservation(token, res.value.getId()));
        steps.add(step("RMI", "Annulation de la réservation", c.trace, null));

        Outcome<CarCatalogTcpClient.TcpResponse> t3 = tcp.send(cmd, r.path, true);
        steps.add(step("TCP", "Dernière interrogation du catalogue", t3.trace,
                t3.ok() ? containsCar(t3.value, carId) : null));

        reply(r, true, Json.obj("carId", carId, "start", start.toString(), "end", end.toString(), "steps", steps),
                null, null);
    }

    private static Map<String, Object> step(String channel, String label, Trace t, Boolean carPresent) {
        return Json.obj("channel", channel, "label", label, "trace", t.toJson(), "carPresent", carPresent);
    }

    private static boolean containsCar(CarCatalogTcpClient.TcpResponse r, int carId) {
        for (CarDto c : r.cars()) if (c.getId() == carId) return true;
        return false;
    }

    // =====================================================================
    //  Sessions et réponses
    // =====================================================================

    private UserDto currentUser(Request r) {
        String token = r.cookie(COOKIE);
        return token == null ? null : sessions.get(token);
    }

    /** Renvoie le jeton de session ou répond 401 si l'utilisateur n'est pas connecté. */
    private String requireToken(Request r) throws IOException {
        String token = r.cookie(COOKIE);
        if (token == null || !sessions.containsKey(token)) {
            sendJson(r.x, 401, Json.obj("ok", false, "error", "Connectez-vous pour continuer.", "needLogin", true));
            return null;
        }
        return token;
    }

    private static String shortToken(String token) {
        return token == null ? "null" : "\"" + token.substring(0, Math.min(8, token.length())) + "…\"";
    }

    private <T> void replyList(Request r, Outcome<List<T>> o) throws IOException {
        List<Object> list = new ArrayList<>();
        for (Object item : o.value) {
            if (item instanceof ReservationDto) list.add(reservationJson((ReservationDto) item));
            else if (item instanceof UserDto) list.add(userJson((UserDto) item));
        }
        reply(r, true, list, null, o.trace);
    }

    private void replyError(Request r, Outcome<?> o) throws IOException {
        if (o.sessionExpired) {
            String token = r.cookie(COOKIE);
            if (token != null) sessions.remove(token);
        }
        int status = o.sessionExpired ? 401 : (o.networkError ? 503 : 200);
        sendJson(r.x, status, Json.obj("ok", false, "error", o.error, "needLogin", o.sessionExpired,
                "trace", o.trace == null ? null : o.trace.toJson()));
    }

    private void reply(Request r, boolean ok, Object data, String error, Trace trace) throws IOException {
        sendJson(r.x, 200, Json.obj("ok", ok, "data", data, "error", error,
                "trace", trace == null ? null : trace.toJson()));
    }

    private static void sendJson(HttpExchange x, int status, Object body) throws IOException {
        byte[] b = Json.write(body).getBytes(StandardCharsets.UTF_8);
        x.getResponseHeaders().set("Content-Type", "application/json; charset=utf-8");
        x.getResponseHeaders().set("Cache-Control", "no-store");
        x.sendResponseHeaders(status, b.length);
        try (OutputStream os = x.getResponseBody()) {
            os.write(b);
        }
    }

    // ----- Conversions DTO → JSON -----

    static Map<String, Object> carJson(CarDto c) {
        return Json.obj("id", c.getId(), "brand", c.getBrand(), "model", c.getModel(), "year", c.getYear(),
                "category", c.getCategory(), "seats", c.getSeats(), "transmission", c.getTransmission(),
                "fuel", c.getFuel(), "pricePerDay", c.getPricePerDay(), "color", c.getColor(),
                "description", c.getDescription(), "active", c.isActive(), "availableToday", c.isAvailableToday());
    }

    static Map<String, Object> reservationJson(ReservationDto r) {
        return Json.obj("id", r.getId(), "carId", r.getCarId(), "carLabel", r.getCarLabel(), "userId", r.getUserId(),
                "userName", r.getUserName(), "userEmail", r.getUserEmail(), "start", r.getStartDate().toString(),
                "end", r.getEndDate().toString(), "days", r.getDays(), "totalPrice", r.getTotalPrice(),
                "status", r.getStatus());
    }

    static Map<String, Object> userJson(UserDto u) {
        return Json.obj("id", u.getId(), "fullName", u.getFullName(), "email", u.getEmail(), "phone", u.getPhone(),
                "role", u.getRole().name(), "reservationCount", u.getReservationCount());
    }

    // =====================================================================
    //  Fichiers statiques (HTML, CSS, JS, polices)
    // =====================================================================

    private void serveStatic(HttpExchange x, String path) throws IOException {
        if (path.equals("/")) path = "/index.html";
        Path file = webRoot.resolve(path.substring(1)).normalize();
        if (!file.startsWith(webRoot) || !Files.isRegularFile(file)) {
            byte[] b = "<h1>404</h1><p>Page introuvable. <a href=\"/\">Retour à l'accueil</a></p>"
                    .getBytes(StandardCharsets.UTF_8);
            x.getResponseHeaders().set("Content-Type", "text/html; charset=utf-8");
            x.sendResponseHeaders(404, b.length);
            try (OutputStream os = x.getResponseBody()) { os.write(b); }
            return;
        }
        byte[] b = Files.readAllBytes(file);
        x.getResponseHeaders().set("Content-Type", contentType(file.getFileName().toString()));
        x.getResponseHeaders().set("Cache-Control", "no-cache");
        x.sendResponseHeaders(200, b.length);
        try (OutputStream os = x.getResponseBody()) { os.write(b); }
    }

    private static String contentType(String name) {
        if (name.endsWith(".html")) return "text/html; charset=utf-8";
        if (name.endsWith(".css")) return "text/css; charset=utf-8";
        if (name.endsWith(".js")) return "application/javascript; charset=utf-8";
        if (name.endsWith(".svg")) return "image/svg+xml";
        if (name.endsWith(".png")) return "image/png";
        if (name.endsWith(".woff2")) return "font/woff2";
        if (name.endsWith(".ico")) return "image/x-icon";
        return "application/octet-stream";
    }

    // =====================================================================
    //  Lecture de la requête HTTP (paramètres d'URL, corps de formulaire, cookies)
    // =====================================================================

    static class Request {
        final HttpExchange x;
        final String path;
        final String method;
        final Map<String, String> params = new HashMap<>();
        final Map<String, String> cookies = new HashMap<>();

        Request(HttpExchange x) throws IOException {
            this.x = x;
            this.path = x.getRequestURI().getPath();
            this.method = x.getRequestMethod().toUpperCase();
            parse(x.getRequestURI().getRawQuery());
            if (method.equals("POST")) {
                parse(new String(x.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
            }
            List<String> header = x.getRequestHeaders().get("Cookie");
            if (header != null) {
                for (String h : header) {
                    for (String c : h.split(";")) {
                        String[] kv = c.trim().split("=", 2);
                        if (kv.length == 2) cookies.put(kv[0], kv[1]);
                    }
                }
            }
        }

        private void parse(String s) {
            if (s == null || s.isEmpty()) return;
            for (String pair : s.split("&")) {
                String[] kv = pair.split("=", 2);
                String k = URLDecoder.decode(kv[0], StandardCharsets.UTF_8);
                String v = kv.length > 1 ? URLDecoder.decode(kv[1], StandardCharsets.UTF_8) : "";
                params.put(k, v);
            }
        }

        String param(String name) {
            return params.getOrDefault(name, "").trim();
        }

        long longParam(String name, long def) {
            try {
                return Long.parseLong(param(name));
            } catch (NumberFormatException e) {
                return def;
            }
        }

        String cookie(String name) {
            String v = cookies.get(name);
            return v == null || v.isEmpty() ? null : v;
        }
    }
}
