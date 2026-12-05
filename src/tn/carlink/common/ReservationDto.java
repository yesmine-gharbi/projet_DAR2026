package tn.carlink.common;

import java.io.Serializable;
import java.time.LocalDate;

/** DTO d'une réservation, enrichi avec le nom de la voiture et du client. */
public class ReservationDto implements Serializable {
    private static final long serialVersionUID = 1L;

    private final int id;
    private final int carId;
    private final String carLabel;
    private final int userId;
    private final String userName;
    private final String userEmail;
    private final LocalDate startDate;
    private final LocalDate endDate;
    private final double totalPrice;
    private final String status; // CONFIRMEE ou ANNULEE

    public ReservationDto(int id, int carId, String carLabel, int userId, String userName, String userEmail,
                          LocalDate startDate, LocalDate endDate, double totalPrice, String status) {
        this.id = id;
        this.carId = carId;
        this.carLabel = carLabel;
        this.userId = userId;
        this.userName = userName;
        this.userEmail = userEmail;
        this.startDate = startDate;
        this.endDate = endDate;
        this.totalPrice = totalPrice;
        this.status = status;
    }

    public int getId() { return id; }
    public int getCarId() { return carId; }
    public String getCarLabel() { return carLabel; }
    public int getUserId() { return userId; }
    public String getUserName() { return userName; }
    public String getUserEmail() { return userEmail; }
    public LocalDate getStartDate() { return startDate; }
    public LocalDate getEndDate() { return endDate; }
    public double getTotalPrice() { return totalPrice; }
    public String getStatus() { return status; }

    /** Nombre de jours facturés (début et fin inclus). */
    public long getDays() {
        return java.time.temporal.ChronoUnit.DAYS.between(startDate, endDate) + 1;
    }

    @Override
    public String toString() {
        return "ReservationDto{#" + id + ", " + carLabel + ", " + startDate + " -> " + endDate
                + ", " + totalPrice + " TND, " + status + "}";
    }
}
