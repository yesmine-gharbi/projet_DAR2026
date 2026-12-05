package tn.carlink.server;

import tn.carlink.common.CarDto;

/** Entité voiture côté serveur (modèle métier). */
public class Car {
    int id;
    String brand;
    String model;
    int year;
    String category;
    int seats;
    String transmission;
    String fuel;
    double pricePerDay;
    String color;
    String description;
    boolean active = true;

    Car(int id) {
        this.id = id;
    }

    /** Libellé lisible : "Toyota Corolla". */
    String label() {
        return brand + " " + model;
    }

    /** Copie les champs modifiables depuis un DTO reçu du client. */
    void updateFrom(CarDto dto) {
        brand = DataStore.clean(dto.getBrand());
        model = DataStore.clean(dto.getModel());
        year = dto.getYear();
        category = DataStore.clean(dto.getCategory());
        seats = dto.getSeats();
        transmission = DataStore.clean(dto.getTransmission());
        fuel = DataStore.clean(dto.getFuel());
        pricePerDay = dto.getPricePerDay();
        color = DataStore.clean(dto.getColor());
        description = DataStore.clean(dto.getDescription());
    }

    CarDto toDto(boolean availableToday) {
        CarDto dto = new CarDto(id, brand, model, year, category, seats, transmission, fuel,
                pricePerDay, color, description, active);
        dto.setAvailableToday(availableToday);
        return dto;
    }
}
