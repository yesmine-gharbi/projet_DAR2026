package tn.carlink.tcp;

import tn.carlink.common.CarDto;

/**
 * Protocole texte du catalogue CarLink (TCP, port 5000 par défaut).
 *
 * <pre>
 * Encodage : UTF-8. Séparateur de messages : fin de ligne "\n".
 * Séparateur de champs : "|" (interdit dans les données).
 *
 * REQUÊTE  : une seule ligne   COMMANDE|arg1|arg2|...
 * RÉPONSE  : OK|n              n = nombre de lignes de données qui suivent
 *            ...n lignes...
 *            END               marqueur de fin de réponse
 *       ou : ERR|message       en cas d'erreur (une seule ligne)
 *
 * Commandes :
 *   PING                                   → PONG|heure du serveur
 *   HELP                                   → liste des commandes
 *   LIST                                   → toutes les voitures
 *   GET|id                                 → une voiture
 *   SEARCH|texte                           → recherche marque/modèle/catégorie/carburant
 *   FILTER|texte|marque|prixMin|prixMax|dispo|début|fin
 *          champs vides = ignorés ; dispo = 1 : libre aujourd'hui ;
 *          début/fin (AAAA-MM-JJ) : libre sur toute la période
 *   AVAILABLE|AAAA-MM-JJ|AAAA-MM-JJ        → voitures libres sur la période
 *   BRANDS                                 → liste des marques
 *   QUIT                                   → BYE puis fermeture de la connexion
 *
 * Ligne voiture :
 *   CAR|id|marque|modèle|année|catégorie|places|boîte|carburant|prix|couleur|active|dispoAujourdhui|description
 * </pre>
 */
public final class TcpProtocol {

    public static final int DEFAULT_PORT = 5000;
    public static final String SEP = "|";
    public static final String OK = "OK";
    public static final String ERR = "ERR";
    public static final String END = "END";

    private TcpProtocol() {
    }

    /** Transforme une voiture en ligne de texte du protocole. */
    public static String encodeCar(CarDto c) {
        return String.join(SEP, "CAR", "" + c.getId(), c.getBrand(), c.getModel(), "" + c.getYear(),
                c.getCategory(), "" + c.getSeats(), c.getTransmission(), c.getFuel(),
                "" + c.getPricePerDay(), c.getColor(), "" + c.isActive(), "" + c.isAvailableToday(),
                c.getDescription() == null ? "" : c.getDescription());
    }

    /** Opération inverse : ligne "CAR|..." vers objet CarDto. */
    public static CarDto decodeCar(String line) {
        String[] f = line.split("\\|", -1);
        if (f.length < 14 || !"CAR".equals(f[0])) {
            throw new IllegalArgumentException("Ligne voiture invalide : " + line);
        }
        CarDto c = new CarDto(Integer.parseInt(f[1]), f[2], f[3], Integer.parseInt(f[4]), f[5],
                Integer.parseInt(f[6]), f[7], f[8], Double.parseDouble(f[9]), f[10], f[13],
                Boolean.parseBoolean(f[11]));
        c.setAvailableToday(Boolean.parseBoolean(f[12]));
        return c;
    }
}
