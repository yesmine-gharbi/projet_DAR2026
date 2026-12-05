package tn.carlink.common;

import java.io.Serializable;
import java.util.LinkedHashMap;
import java.util.Map;

/** Statistiques de gestion pour le tableau de bord administrateur. */
public class StatsDto implements Serializable {
    private static final long serialVersionUID = 1L;

    private final int totalCars;
    private final int activeCars;
    private final int totalReservations;
    private final int confirmedReservations;
    private final int clients;
    private final double revenue;
    private final LinkedHashMap<String, Integer> reservationsByCar;

    public StatsDto(int totalCars, int activeCars, int totalReservations, int confirmedReservations,
                    int clients, double revenue, Map<String, Integer> reservationsByCar) {
        this.totalCars = totalCars;
        this.activeCars = activeCars;
        this.totalReservations = totalReservations;
        this.confirmedReservations = confirmedReservations;
        this.clients = clients;
        this.revenue = revenue;
        this.reservationsByCar = new LinkedHashMap<>(reservationsByCar);
    }

    public int getTotalCars() { return totalCars; }
    public int getActiveCars() { return activeCars; }
    public int getTotalReservations() { return totalReservations; }
    public int getConfirmedReservations() { return confirmedReservations; }
    public int getClients() { return clients; }
    public double getRevenue() { return revenue; }
    public Map<String, Integer> getReservationsByCar() { return reservationsByCar; }

    @Override
    public String toString() {
        return "StatsDto{voitures=" + totalCars + ", réservations=" + totalReservations
                + ", clients=" + clients + ", CA=" + revenue + " TND}";
    }
}
