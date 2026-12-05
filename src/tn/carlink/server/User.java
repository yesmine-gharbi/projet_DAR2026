package tn.carlink.server;

import tn.carlink.common.Role;

/** Entité utilisateur côté serveur. Le mot de passe est stocké haché (SHA-256 + sel). */
public class User {
    int id;
    String fullName;
    String email;
    String phone;
    Role role;
    String salt;
    String passwordHash;

    User(int id, String fullName, String email, String phone, Role role, String salt, String passwordHash) {
        this.id = id;
        this.fullName = fullName;
        this.email = email;
        this.phone = phone;
        this.role = role;
        this.salt = salt;
        this.passwordHash = passwordHash;
    }
}
