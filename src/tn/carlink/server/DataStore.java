package tn.carlink.server;

import tn.carlink.common.CarDto;
import tn.carlink.common.CarLinkException;
import tn.carlink.common.ReservationDto;
import tn.carlink.common.Role;
import tn.carlink.common.StatsDto;
import tn.carlink.common.UserDto;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.StandardCopyOption;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeSet;

/**
 * Dépôt de données partagé par le serveur TCP et le serveur RMI.
 *
 * Les deux serveurs tournent dans le même processus (voir CarLinkServerMain)
 * et reçoivent la MÊME instance de DataStore : une réservation faite via RMI
 * est donc immédiatement visible dans le catalogue servi par TCP.
 *
 * Toutes les méthodes publiques sont "synchronized" : un seul thread à la fois
 * peut lire ou modifier les données. Cela empêche deux réservations simultanées
 * de la même voiture sur la même période (vérification + ajout = opération atomique).
 *
 * Les données sont sauvegardées dans des fichiers texte du dossier data/.
 */
public class DataStore {

    private final Map<Integer, Car> cars = new LinkedHashMap<>();
    private final Map<Integer, User> users = new LinkedHashMap<>();
    private final Map<Integer, Reservation> reservations = new LinkedHashMap<>();
    private int nextCarId = 1;
    private int nextUserId = 1;
    private int nextReservationId = 1;

    private final Path dataDir;
    private final SecureRandom random = new SecureRandom();

    public DataStore(String dataDirectory) {
        this.dataDir = Paths.get(dataDirectory);
        if (Files.exists(dataDir.resolve("cars.txt"))) {
            load();
            System.out.println("[Données] Chargées depuis " + dataDir.toAbsolutePath()
                    + " : " + cars.size() + " voitures, " + users.size() + " utilisateurs, "
                    + reservations.size() + " réservations.");
        } else {
            seed();
            save();
            System.out.println("[Données] Jeu de démonstration créé dans " + dataDir.toAbsolutePath());
        }
    }

    // =====================================================================
    //  Lecture du catalogue (utilisée par le serveur TCP)
    // =====================================================================

    public synchronized List<CarDto> listCars() {
        List<CarDto> list = new ArrayList<>();
        for (Car c : cars.values()) list.add(toDto(c));
        return list;
    }

    public synchronized CarDto getCar(int id) {
        Car c = cars.get(id);
        return c == null ? null : toDto(c);
    }

    /** Recherche plein texte sur marque, modèle, catégorie et carburant. */
    public synchronized List<CarDto> searchCars(String keyword) {
        String k = keyword == null ? "" : keyword.trim().toLowerCase(Locale.ROOT);
        List<CarDto> list = new ArrayList<>();
        for (Car c : cars.values()) {
            String text = (c.brand + " " + c.model + " " + c.category + " " + c.fuel).toLowerCase(Locale.ROOT);
            if (k.isEmpty() || text.contains(k)) list.add(toDto(c));
        }
        return list;
    }

    /**
     * Filtre combiné. Un paramètre null ou vide est ignoré.
     * @param availableOnly si vrai : seulement les voitures actives et libres aujourd'hui
     * @param start,end     si renseignés : seulement les voitures actives et libres sur cette période
     */
    public synchronized List<CarDto> filterCars(String keyword, String brand, Double minPrice,
                                                Double maxPrice, boolean availableOnly,
                                                LocalDate start, LocalDate end) {
        List<CarDto> list = new ArrayList<>();
        for (CarDto c : searchCars(keyword)) {
            if (brand != null && !brand.isBlank() && !c.getBrand().equalsIgnoreCase(brand.trim())) continue;
            if (minPrice != null && c.getPricePerDay() < minPrice) continue;
            if (maxPrice != null && c.getPricePerDay() > maxPrice) continue;
            if (availableOnly && !c.isAvailableToday()) continue;
            if (start != null && end != null && !(c.isActive() && isFree(c.getId(), start, end))) continue;
            list.add(c);
        }
        return list;
    }

    /** Voitures actives sans réservation confirmée qui chevauche [start, end]. */
    public synchronized List<CarDto> availableBetween(LocalDate start, LocalDate end) {
        List<CarDto> list = new ArrayList<>();
        for (Car c : cars.values()) {
            if (c.active && isFree(c.id, start, end)) list.add(toDto(c));
        }
        return list;
    }

    public synchronized List<String> brands() {
        TreeSet<String> set = new TreeSet<>();
        for (Car c : cars.values()) set.add(c.brand);
        return new ArrayList<>(set);
    }

    // =====================================================================
    //  Comptes utilisateurs (utilisés par le serveur RMI)
    // =====================================================================

    public synchronized UserDto register(String fullName, String email, String phone, String password)
            throws CarLinkException {
        fullName = clean(fullName);
        email = clean(email).toLowerCase(Locale.ROOT);
        phone = clean(phone);
        if (fullName.length() < 3) throw new CarLinkException("Le nom complet doit contenir au moins 3 caractères.");
        if (!email.matches("^[\\w.+-]+@[\\w-]+(\\.[\\w-]+)+$")) throw new CarLinkException("Adresse e-mail invalide.");
        if (password == null || password.length() < 6)
            throw new CarLinkException("Le mot de passe doit contenir au moins 6 caractères.");
        if (findUserByEmail(email) != null) throw new CarLinkException("Un compte existe déjà avec cet e-mail.");

        String salt = newSalt();
        User u = new User(nextUserId++, fullName, email, phone, Role.CLIENT, salt, hash(salt, password));
        users.put(u.id, u);
        save();
        return toDto(u);
    }

    /** Vérifie e-mail + mot de passe. Renvoie l'utilisateur ou lève une exception. */
    public synchronized UserDto authenticate(String email, String password) throws CarLinkException {
        User u = findUserByEmail(clean(email).toLowerCase(Locale.ROOT));
        if (u == null || password == null || !u.passwordHash.equals(hash(u.salt, password))) {
            throw new CarLinkException("E-mail ou mot de passe incorrect.");
        }
        return toDto(u);
    }

    public synchronized UserDto getUser(int id) {
        User u = users.get(id);
        return u == null ? null : toDto(u);
    }

    public synchronized List<UserDto> allUsers() {
        List<UserDto> list = new ArrayList<>();
        for (User u : users.values()) list.add(toDto(u));
        return list;
    }

    // =====================================================================
    //  Réservations
    // =====================================================================

    /**
     * Crée une réservation. Méthode synchronized : la vérification de disponibilité
     * et l'ajout se font sans qu'un autre thread puisse s'intercaler.
     */
    public synchronized ReservationDto reserve(int userId, int carId, LocalDate start, LocalDate end)
            throws CarLinkException {
        if (start == null || end == null) throw new CarLinkException("Les dates de début et de fin sont obligatoires.");
        if (end.isBefore(start)) throw new CarLinkException("La date de fin ne peut pas être antérieure à la date de début.");
        if (start.isBefore(LocalDate.now())) throw new CarLinkException("La date de début ne peut pas être dans le passé.");
        Car car = cars.get(carId);
        if (car == null) throw new CarLinkException("Voiture introuvable (id " + carId + ").");
        if (!car.active) throw new CarLinkException("Cette voiture est désactivée et ne peut pas être réservée.");
        if (!users.containsKey(userId)) throw new CarLinkException("Utilisateur inconnu.");
        if (!isFree(carId, start, end)) {
            throw new CarLinkException("La " + car.label() + " est déjà réservée sur tout ou partie de cette période.");
        }
        long days = ChronoUnit.DAYS.between(start, end) + 1;
        Reservation r = new Reservation(nextReservationId++, carId, userId, start, end,
                days * car.pricePerDay, Reservation.CONFIRMED);
        reservations.put(r.id, r);
        save();
        return toDto(r);
    }

    /** Annule une réservation. Un client ne peut annuler que les siennes ; un admin peut tout annuler. */
    public synchronized ReservationDto cancel(int userId, boolean isAdmin, int reservationId) throws CarLinkException {
        Reservation r = reservations.get(reservationId);
        if (r == null) throw new CarLinkException("Réservation #" + reservationId + " introuvable.");
        if (r.userId != userId && !isAdmin) {
            throw new CarLinkException("Vous ne pouvez pas annuler la réservation d'un autre utilisateur.");
        }
        if (!r.isConfirmed()) throw new CarLinkException("Cette réservation est déjà annulée.");
        r.status = Reservation.CANCELLED;
        save();
        return toDto(r);
    }

    public synchronized List<ReservationDto> reservationsOf(int userId) {
        List<ReservationDto> list = new ArrayList<>();
        for (Reservation r : reservations.values()) if (r.userId == userId) list.add(toDto(r));
        list.sort(Comparator.comparing(ReservationDto::getStartDate).reversed());
        return list;
    }

    public synchronized List<ReservationDto> allReservations() {
        List<ReservationDto> list = new ArrayList<>();
        for (Reservation r : reservations.values()) list.add(toDto(r));
        list.sort(Comparator.comparing(ReservationDto::getId).reversed());
        return list;
    }

    // =====================================================================
    //  Administration du parc
    // =====================================================================

    public synchronized CarDto addCar(CarDto dto) throws CarLinkException {
        validateCar(dto);
        Car c = new Car(nextCarId++);
        c.updateFrom(dto);
        c.active = true;
        cars.put(c.id, c);
        save();
        return toDto(c);
    }

    public synchronized CarDto updateCar(CarDto dto) throws CarLinkException {
        Car c = cars.get(dto.getId());
        if (c == null) throw new CarLinkException("Voiture introuvable (id " + dto.getId() + ").");
        validateCar(dto);
        c.updateFrom(dto);
        save();
        return toDto(c);
    }

    public synchronized CarDto setCarActive(int carId, boolean active) throws CarLinkException {
        Car c = cars.get(carId);
        if (c == null) throw new CarLinkException("Voiture introuvable (id " + carId + ").");
        c.active = active;
        save();
        return toDto(c);
    }

    public synchronized StatsDto statistics() {
        int active = 0;
        for (Car c : cars.values()) if (c.active) active++;
        int confirmed = 0;
        double revenue = 0;
        Map<String, Integer> byCar = new LinkedHashMap<>();
        for (Car c : cars.values()) byCar.put(c.label(), 0);
        for (Reservation r : reservations.values()) {
            if (!r.isConfirmed()) continue;
            confirmed++;
            revenue += r.totalPrice;
            Car c = cars.get(r.carId);
            if (c != null) byCar.merge(c.label(), 1, Integer::sum);
        }
        int clients = 0;
        for (User u : users.values()) if (u.role == Role.CLIENT) clients++;
        return new StatsDto(cars.size(), active, reservations.size(), confirmed, clients, revenue, byCar);
    }

    // =====================================================================
    //  Outils internes
    // =====================================================================

    private boolean isFree(int carId, LocalDate start, LocalDate end) {
        for (Reservation r : reservations.values()) {
            if (r.carId == carId && r.isConfirmed() && r.overlaps(start, end)) return false;
        }
        return true;
    }

    private CarDto toDto(Car c) {
        LocalDate today = LocalDate.now();
        return c.toDto(c.active && isFree(c.id, today, today));
    }

    private UserDto toDto(User u) {
        int count = 0;
        for (Reservation r : reservations.values()) if (r.userId == u.id) count++;
        return new UserDto(u.id, u.fullName, u.email, u.phone, u.role, count);
    }

    private ReservationDto toDto(Reservation r) {
        Car c = cars.get(r.carId);
        User u = users.get(r.userId);
        return new ReservationDto(r.id, r.carId, c == null ? "Voiture supprimée" : c.label(),
                r.userId, u == null ? "?" : u.fullName, u == null ? "?" : u.email,
                r.start, r.end, r.totalPrice, r.status);
    }

    private User findUserByEmail(String email) {
        for (User u : users.values()) if (u.email.equalsIgnoreCase(email)) return u;
        return null;
    }

    private void validateCar(CarDto d) throws CarLinkException {
        if (d == null) throw new CarLinkException("Données de voiture manquantes.");
        if (clean(d.getBrand()).isEmpty() || clean(d.getModel()).isEmpty())
            throw new CarLinkException("La marque et le modèle sont obligatoires.");
        int maxYear = LocalDate.now().getYear() + 1;
        if (d.getYear() < 1990 || d.getYear() > maxYear)
            throw new CarLinkException("L'année doit être comprise entre 1990 et " + maxYear + ".");
        if (d.getPricePerDay() <= 0) throw new CarLinkException("Le prix par jour doit être positif.");
        if (d.getSeats() < 1 || d.getSeats() > 9) throw new CarLinkException("Le nombre de places doit être entre 1 et 9.");
    }

    /** Supprime les caractères réservés au protocole TCP et au format des fichiers. */
    static String clean(String s) {
        return s == null ? "" : s.replace('|', '/').replace('\n', ' ').replace('\r', ' ').trim();
    }

    private String newSalt() {
        byte[] b = new byte[16];
        random.nextBytes(b);
        return toHex(b);
    }

    private static String hash(String salt, String password) {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            return toHex(md.digest((salt + password).getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    private static String toHex(byte[] bytes) {
        StringBuilder sb = new StringBuilder();
        for (byte b : bytes) sb.append(String.format("%02x", b));
        return sb.toString();
    }

    // =====================================================================
    //  Persistance dans des fichiers texte (format : champs séparés par |)
    // =====================================================================

    private void save() {
        try {
            Files.createDirectories(dataDir);
            List<String> carLines = new ArrayList<>();
            for (Car c : cars.values()) {
                carLines.add(String.join("|", "" + c.id, c.brand, c.model, "" + c.year, c.category, "" + c.seats,
                        c.transmission, c.fuel, "" + c.pricePerDay, c.color, "" + c.active, c.description));
            }
            List<String> userLines = new ArrayList<>();
            for (User u : users.values()) {
                userLines.add(String.join("|", "" + u.id, u.fullName, u.email, u.phone, u.role.name(),
                        u.salt, u.passwordHash));
            }
            List<String> resLines = new ArrayList<>();
            for (Reservation r : reservations.values()) {
                resLines.add(String.join("|", "" + r.id, "" + r.carId, "" + r.userId, r.start.toString(),
                        r.end.toString(), "" + r.totalPrice, r.status));
            }
            write("cars.txt", carLines);
            write("users.txt", userLines);
            write("reservations.txt", resLines);
        } catch (IOException e) {
            System.err.println("[Données] Échec de la sauvegarde : " + e.getMessage());
        }
    }

    /** Écrit d'abord un fichier temporaire puis le renomme : pas de fichier à moitié écrit. */
    private void write(String name, List<String> lines) throws IOException {
        Path tmp = dataDir.resolve(name + ".tmp");
        Files.write(tmp, lines, StandardCharsets.UTF_8);
        Files.move(tmp, dataDir.resolve(name), StandardCopyOption.REPLACE_EXISTING);
    }

    private void load() {
        try {
            for (String line : readLines("cars.txt")) {
                String[] f = line.split("\\|", -1);
                Car c = new Car(Integer.parseInt(f[0]));
                c.brand = f[1]; c.model = f[2]; c.year = Integer.parseInt(f[3]); c.category = f[4];
                c.seats = Integer.parseInt(f[5]); c.transmission = f[6]; c.fuel = f[7];
                c.pricePerDay = Double.parseDouble(f[8]); c.color = f[9]; c.active = Boolean.parseBoolean(f[10]);
                c.description = f.length > 11 ? f[11] : "";
                cars.put(c.id, c);
                nextCarId = Math.max(nextCarId, c.id + 1);
            }
            for (String line : readLines("users.txt")) {
                String[] f = line.split("\\|", -1);
                User u = new User(Integer.parseInt(f[0]), f[1], f[2], f[3], Role.valueOf(f[4]), f[5], f[6]);
                users.put(u.id, u);
                nextUserId = Math.max(nextUserId, u.id + 1);
            }
            for (String line : readLines("reservations.txt")) {
                String[] f = line.split("\\|", -1);
                Reservation r = new Reservation(Integer.parseInt(f[0]), Integer.parseInt(f[1]), Integer.parseInt(f[2]),
                        LocalDate.parse(f[3]), LocalDate.parse(f[4]), Double.parseDouble(f[5]), f[6]);
                reservations.put(r.id, r);
                nextReservationId = Math.max(nextReservationId, r.id + 1);
            }
        } catch (IOException | RuntimeException e) {
            throw new IllegalStateException("Fichiers de données illisibles dans " + dataDir.toAbsolutePath()
                    + " (supprimez le dossier data/ pour repartir du jeu de démonstration) : " + e.getMessage(), e);
        }
    }

    private List<String> readLines(String name) throws IOException {
        Path p = dataDir.resolve(name);
        List<String> out = new ArrayList<>();
        if (!Files.exists(p)) return out;
        for (String l : Files.readAllLines(p, StandardCharsets.UTF_8)) if (!l.isBlank()) out.add(l);
        return out;
    }

    /** Jeu de données de démonstration : 12 voitures, 1 admin, 2 clients, 3 réservations. */
    private void seed() {
        addSeedCar("Kia", "Picanto", 2023, "Citadine", 4, "Manuelle", "Essence", 70, "#C8102E",
                "Petite citadine idéale pour la ville, très économique.");
        addSeedCar("Hyundai", "i10", 2022, "Citadine", 4, "Manuelle", "Essence", 75, "#F2F2F2",
                "Citadine maniable, climatisation et Bluetooth.");
        addSeedCar("Renault", "Clio 5", 2023, "Citadine", 5, "Manuelle", "Diesel", 90, "#E36B1E",
                "Polyvalente et sobre, parfaite pour les trajets ville et route.");
        addSeedCar("Peugeot", "208", 2024, "Citadine", 5, "Automatique", "Essence", 95, "#2A63B8",
                "Boîte automatique, écran tactile et caméra de recul.");
        addSeedCar("Volkswagen", "Polo", 2022, "Citadine", 5, "Manuelle", "Essence", 100, "#5E6670",
                "Finition soignée, confortable sur autoroute.");
        addSeedCar("Toyota", "Yaris Hybride", 2024, "Citadine", 5, "Automatique", "Hybride", 115, "#1F8A70",
                "Hybride très sobre, idéale pour réduire la consommation.");
        addSeedCar("Dacia", "Duster", 2023, "SUV", 5, "Manuelle", "Diesel", 120, "#8A6D3B",
                "SUV robuste, grand coffre, parfait pour le sud tunisien.");
        addSeedCar("Toyota", "Corolla", 2023, "Berline", 5, "Automatique", "Hybride", 135, "#D9D9D9",
                "Berline fiable et spacieuse pour les longs trajets.");
        addSeedCar("Hyundai", "Tucson", 2024, "SUV", 5, "Automatique", "Diesel", 180, "#1D2B3A",
                "SUV familial bien équipé, grand confort.");
        addSeedCar("Kia", "Sportage", 2024, "SUV", 5, "Automatique", "Hybride", 190, "#7A1F2B",
                "SUV hybride moderne avec aides à la conduite.");
        addSeedCar("Peugeot", "3008", 2023, "SUV", 5, "Automatique", "Diesel", 200, "#3C4A5C",
                "SUV premium, i-Cockpit et grand coffre.");
        addSeedCar("Mercedes", "Classe C", 2023, "Berline", 5, "Automatique", "Essence", 320, "#101820",
                "Berline haut de gamme pour vos déplacements professionnels.");

        String s1 = newSalt();
        users.put(nextUserId, new User(nextUserId++, "Administrateur CarLink", "admin@carlink.tn", "71 000 000",
                Role.ADMIN, s1, hash(s1, "admin123")));
        String s2 = newSalt();
        users.put(nextUserId, new User(nextUserId++, "Sami Ben Ali", "client@carlink.tn", "98 123 456",
                Role.CLIENT, s2, hash(s2, "client123")));
        String s3 = newSalt();
        users.put(nextUserId, new User(nextUserId++, "Amira Trabelsi", "amira@carlink.tn", "55 987 654",
                Role.CLIENT, s3, hash(s3, "amira123")));

        LocalDate today = LocalDate.now();
        addSeedReservation(4, 2, today.minusDays(1), today.plusDays(2), Reservation.CONFIRMED);   // 208 occupée aujourd'hui
        addSeedReservation(8, 2, today.plusDays(10), today.plusDays(14), Reservation.CONFIRMED);  // Corolla plus tard
        addSeedReservation(9, 3, today.plusDays(3), today.plusDays(5), Reservation.CONFIRMED);    // Tucson
        addSeedReservation(1, 3, today.minusDays(20), today.minusDays(18), Reservation.CANCELLED);
    }

    private void addSeedCar(String brand, String model, int year, String cat, int seats, String trans,
                            String fuel, double price, String color, String desc) {
        Car c = new Car(nextCarId++);
        c.brand = brand; c.model = model; c.year = year; c.category = cat; c.seats = seats;
        c.transmission = trans; c.fuel = fuel; c.pricePerDay = price; c.color = color; c.description = desc;
        cars.put(c.id, c);
    }

    private void addSeedReservation(int carId, int userId, LocalDate s, LocalDate e, String status) {
        double total = (ChronoUnit.DAYS.between(s, e) + 1) * cars.get(carId).pricePerDay;
        Reservation r = new Reservation(nextReservationId++, carId, userId, s, e, total, status);
        reservations.put(r.id, r);
    }
}
