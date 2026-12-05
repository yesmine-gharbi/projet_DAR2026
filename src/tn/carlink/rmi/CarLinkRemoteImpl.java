package tn.carlink.rmi;

import tn.carlink.common.CarDto;
import tn.carlink.common.CarLinkException;
import tn.carlink.common.CarLinkRemote;
import tn.carlink.common.ReservationDto;
import tn.carlink.common.SessionDto;
import tn.carlink.common.StatsDto;
import tn.carlink.common.UserDto;
import tn.carlink.server.DataStore;

import java.rmi.RemoteException;
import java.rmi.server.RemoteServer;
import java.rmi.server.ServerNotActiveException;
import java.rmi.server.UnicastRemoteObject;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Implémentation de l'objet distant RMI.
 *
 * En héritant de UnicastRemoteObject, l'objet est "exporté" : RMI ouvre un port
 * d'écoute et chaque appel d'un client exécute la méthode correspondante ici,
 * dans un thread fourni par RMI. Les paramètres et les valeurs de retour
 * (CarDto, ReservationDto, LocalDate...) sont sérialisés automatiquement.
 *
 * Sécurité : les sessions (jeton → id utilisateur) sont gérées ici. Les méthodes
 * d'administration vérifient le rôle ADMIN côté serveur.
 */
public class CarLinkRemoteImpl extends UnicastRemoteObject implements CarLinkRemote {
    private static final long serialVersionUID = 1L;

    private final transient DataStore store;
    private final transient Map<String, Integer> sessions = new ConcurrentHashMap<>();

    public CarLinkRemoteImpl(DataStore store, int exportPort) throws RemoteException {
        super(exportPort);
        this.store = store;
    }

    // ---------------- Comptes ----------------

    @Override
    public UserDto register(String fullName, String email, String phone, String password)
            throws RemoteException, CarLinkException {
        log("register(" + email + ")");
        return store.register(fullName, email, phone, password);
    }

    @Override
    public SessionDto login(String email, String password) throws RemoteException, CarLinkException {
        log("login(" + email + ")");
        UserDto user = store.authenticate(email, password);
        String token = UUID.randomUUID().toString();
        sessions.put(token, user.getId());
        return new SessionDto(token, user);
    }

    @Override
    public void logout(String token) throws RemoteException {
        log("logout()");
        if (token != null) sessions.remove(token);
    }

    // ---------------- Réservations ----------------

    @Override
    public ReservationDto reserve(String token, int carId, LocalDate start, LocalDate end)
            throws RemoteException, CarLinkException {
        UserDto u = requireUser(token);
        log("reserve(voiture " + carId + ", " + start + " → " + end + ") par " + u.getEmail());
        return store.reserve(u.getId(), carId, start, end);
    }

    @Override
    public ReservationDto cancelReservation(String token, int reservationId) throws RemoteException, CarLinkException {
        UserDto u = requireUser(token);
        log("cancelReservation(#" + reservationId + ") par " + u.getEmail());
        return store.cancel(u.getId(), u.isAdmin(), reservationId);
    }

    @Override
    public List<ReservationDto> myReservations(String token) throws RemoteException, CarLinkException {
        UserDto u = requireUser(token);
        log("myReservations() pour " + u.getEmail());
        return store.reservationsOf(u.getId());
    }

    // ---------------- Administration ----------------

    @Override
    public CarDto addCar(String token, CarDto car) throws RemoteException, CarLinkException {
        requireAdmin(token);
        log("addCar(" + car.getBrand() + " " + car.getModel() + ")");
        return store.addCar(car);
    }

    @Override
    public CarDto updateCar(String token, CarDto car) throws RemoteException, CarLinkException {
        requireAdmin(token);
        log("updateCar(id " + car.getId() + ")");
        return store.updateCar(car);
    }

    @Override
    public CarDto setCarActive(String token, int carId, boolean active) throws RemoteException, CarLinkException {
        requireAdmin(token);
        log("setCarActive(id " + carId + ", " + active + ")");
        return store.setCarActive(carId, active);
    }

    @Override
    public List<ReservationDto> allReservations(String token) throws RemoteException, CarLinkException {
        requireAdmin(token);
        log("allReservations()");
        return store.allReservations();
    }

    @Override
    public List<UserDto> allUsers(String token) throws RemoteException, CarLinkException {
        requireAdmin(token);
        log("allUsers()");
        return store.allUsers();
    }

    @Override
    public StatsDto statistics(String token) throws RemoteException, CarLinkException {
        requireAdmin(token);
        log("statistics()");
        return store.statistics();
    }

    @Override
    public String ping() throws RemoteException {
        return "PONG " + LocalTime.now().truncatedTo(ChronoUnit.SECONDS);
    }

    // ---------------- Contrôles d'accès ----------------

    private UserDto requireUser(String token) throws CarLinkException {
        Integer id = token == null ? null : sessions.get(token);
        UserDto u = id == null ? null : store.getUser(id);
        if (u == null) throw new CarLinkException("Session invalide ou expirée : veuillez vous reconnecter.");
        return u;
    }

    private UserDto requireAdmin(String token) throws CarLinkException {
        UserDto u = requireUser(token);
        if (!u.isAdmin()) throw new CarLinkException("Accès refusé : cette opération est réservée à l'administrateur.");
        return u;
    }

    private static void log(String call) {
        String host;
        try {
            host = RemoteServer.getClientHost();
        } catch (ServerNotActiveException e) {
            host = "local";
        }
        System.out.println("[RMI] appel distant depuis " + host + " : " + call
                + "  (thread " + Thread.currentThread().getName() + ")");
    }
}
