package asm;
public interface NotificationSender {
    /** Devuelve codigo de aceptacion tecnica. No acredita lectura humana. */
    int send(Notification n) throws Exception;
    final class Failure extends Exception {
        public final String code; public final Integer response;
        public Failure(String code,Integer response) {super(code); this.code=code; this.response=response;}
    }
}
