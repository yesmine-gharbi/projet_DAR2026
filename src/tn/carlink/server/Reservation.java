package tn.carlink.server;

import java.time.LocalDate;

/** Entité réservation : relie un utilisateur (userId) à une voiture (carId) sur une période. */
public class Reservation {
    static final String CONFIRMED = "CONFIRMEE";
    static final String CANCELLED = "ANNULEE";

    int id;
    int carId;
    int userId;
    LocalDate start;
    LocalDate end;
    double totalPrice;
    String status;

    Reservation(int id, int carId, int userId, LocalDate start, LocalDate end, double totalPrice, String status) {
        this.id = id;
        this.carId = carId;
        this.userId = userId;
        this.start = start;
        this.end = end;
        this.totalPrice = totalPrice;
        this.status = status;
    }

    boolean isConfirmed() {
        return CONFIRMED.equals(status);
    }

    /** Vrai si la période [s, e] chevauche cette réservation (bornes incluses). */
    boolean overlaps(LocalDate s, LocalDate e) {
        return !e.isBefore(start) && !s.isAfter(end);
    }
}
