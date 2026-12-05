package tn.carlink.common;

import java.io.Serializable;

/**
 * Résultat d'une connexion réussie : un jeton de session généré par le serveur RMI
 * et les informations de l'utilisateur. Le jeton doit être renvoyé à chaque appel protégé.
 */
public class SessionDto implements Serializable {
    private static final long serialVersionUID = 1L;

    private final String token;
    private final UserDto user;

    public SessionDto(String token, UserDto user) {
        this.token = token;
        this.user = user;
    }

    public String getToken() { return token; }
    public UserDto getUser() { return user; }

    @Override
    public String toString() {
        return "SessionDto{token=" + token.substring(0, 8) + "…, user=" + user + "}";
    }
}
