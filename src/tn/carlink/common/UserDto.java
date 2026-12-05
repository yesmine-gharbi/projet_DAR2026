package tn.carlink.common;

import java.io.Serializable;

/** DTO d'un utilisateur. Ne contient jamais le mot de passe. */
public class UserDto implements Serializable {
    private static final long serialVersionUID = 1L;

    private final int id;
    private final String fullName;
    private final String email;
    private final String phone;
    private final Role role;
    private final int reservationCount;

    public UserDto(int id, String fullName, String email, String phone, Role role, int reservationCount) {
        this.id = id;
        this.fullName = fullName;
        this.email = email;
        this.phone = phone;
        this.role = role;
        this.reservationCount = reservationCount;
    }

    public int getId() { return id; }
    public String getFullName() { return fullName; }
    public String getEmail() { return email; }
    public String getPhone() { return phone; }
    public Role getRole() { return role; }
    public int getReservationCount() { return reservationCount; }
    public boolean isAdmin() { return role == Role.ADMIN; }

    @Override
    public String toString() {
        return "UserDto{id=" + id + ", " + email + ", role=" + role + "}";
    }
}
