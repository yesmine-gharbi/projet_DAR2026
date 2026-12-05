package tn.carlink.common;

import java.rmi.Remote;
import java.rmi.RemoteException;
import java.time.LocalDate;
import java.util.List;

/**
 * Interface distante Java RMI de CarLink.
 *
 * Elle est partagée entre le serveur (qui l'implémente) et les clients
 * (qui reçoivent un "stub" depuis le registre RMI). Chaque méthode déclare
 * RemoteException (erreur réseau) et CarLinkException (erreur métier).
 *
 * Les méthodes protégées reçoivent le jeton de session obtenu par login().
 */
public interface CarLinkRemote extends Remote {

    /** Nom sous lequel l'objet distant est enregistré dans le registre RMI. */
    String SERVICE_NAME = "CarLinkService";

    // ---------- Comptes ----------
    UserDto register(String fullName, String email, String phone, String password)
            throws RemoteException, CarLinkException;

    SessionDto login(String email, String password) throws RemoteException, CarLinkException;

    void logout(String token) throws RemoteException;

    // ---------- Réservations (client) ----------
    ReservationDto reserve(String token, int carId, LocalDate start, LocalDate end)
            throws RemoteException, CarLinkException;

    ReservationDto cancelReservation(String token, int reservationId)
            throws RemoteException, CarLinkException;

    List<ReservationDto> myReservations(String token) throws RemoteException, CarLinkException;

    // ---------- Administration ----------
    CarDto addCar(String token, CarDto car) throws RemoteException, CarLinkException;

    CarDto updateCar(String token, CarDto car) throws RemoteException, CarLinkException;

    CarDto setCarActive(String token, int carId, boolean active) throws RemoteException, CarLinkException;

    List<ReservationDto> allReservations(String token) throws RemoteException, CarLinkException;

    List<UserDto> allUsers(String token) throws RemoteException, CarLinkException;

    StatsDto statistics(String token) throws RemoteException, CarLinkException;

    /** Test de connectivité : renvoie l'heure du serveur. */
    String ping() throws RemoteException;
}
