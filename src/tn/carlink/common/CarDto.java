package tn.carlink.common;

import java.io.Serializable;

/**
 * Objet de transfert (DTO) d'une voiture.
 * Utilisé par RMI (sérialisation Java) et converti en ligne texte pour TCP.
 */
public class CarDto implements Serializable {
    private static final long serialVersionUID = 1L;

    private int id;
    private String brand;
    private String model;
    private int year;
    private String category;      // Citadine, Berline, SUV, Utilitaire
    private int seats;
    private String transmission;  // Manuelle / Automatique
    private String fuel;          // Essence / Diesel / Hybride / Électrique
    private double pricePerDay;   // en TND
    private String color;         // couleur hexadécimale pour l'illustration
    private String description;
    private boolean active;           // false = désactivée par l'administrateur
    private boolean availableToday;   // calculé : active et non réservée aujourd'hui

    public CarDto() {
    }

    public CarDto(int id, String brand, String model, int year, String category, int seats,
                  String transmission, String fuel, double pricePerDay, String color,
                  String description, boolean active) {
        this.id = id;
        this.brand = brand;
        this.model = model;
        this.year = year;
        this.category = category;
        this.seats = seats;
        this.transmission = transmission;
        this.fuel = fuel;
        this.pricePerDay = pricePerDay;
        this.color = color;
        this.description = description;
        this.active = active;
    }

    public int getId() { return id; }
    public void setId(int id) { this.id = id; }
    public String getBrand() { return brand; }
    public void setBrand(String brand) { this.brand = brand; }
    public String getModel() { return model; }
    public void setModel(String model) { this.model = model; }
    public int getYear() { return year; }
    public void setYear(int year) { this.year = year; }
    public String getCategory() { return category; }
    public void setCategory(String category) { this.category = category; }
    public int getSeats() { return seats; }
    public void setSeats(int seats) { this.seats = seats; }
    public String getTransmission() { return transmission; }
    public void setTransmission(String transmission) { this.transmission = transmission; }
    public String getFuel() { return fuel; }
    public void setFuel(String fuel) { this.fuel = fuel; }
    public double getPricePerDay() { return pricePerDay; }
    public void setPricePerDay(double pricePerDay) { this.pricePerDay = pricePerDay; }
    public String getColor() { return color; }
    public void setColor(String color) { this.color = color; }
    public String getDescription() { return description; }
    public void setDescription(String description) { this.description = description; }
    public boolean isActive() { return active; }
    public void setActive(boolean active) { this.active = active; }
    public boolean isAvailableToday() { return availableToday; }
    public void setAvailableToday(boolean availableToday) { this.availableToday = availableToday; }

    @Override
    public String toString() {
        return "CarDto{id=" + id + ", " + brand + " " + model + ", " + pricePerDay + " TND/j, active=" + active + "}";
    }
}
