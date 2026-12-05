package tn.carlink.common;

/**
 * Exception métier transmise du serveur RMI vers le client.
 * Comme toute exception Java, elle est Serializable : RMI la transporte
 * à travers le réseau et le client la reçoit comme une exception locale.
 */
public class CarLinkException extends Exception {
    private static final long serialVersionUID = 1L;

    public CarLinkException(String message) {
        super(message);
    }
}
