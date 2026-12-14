package asm;

import java.io.Console;
import java.util.Properties;

/** Limite compartido por consola, argumentos, lector y plan de notificaciones. */
public final class LookbackHours {
    private LookbackHours() {}
    public static final class RangeError extends IllegalArgumentException {RangeError(String message){super(message);}}
    public static int parse(String input) {
        String value=input==null?"":input.trim();
        if(!value.matches("[0-9]{1,3}"))throw new RangeError("HORAS_INVALIDAS: indicar un entero entre 1 y 100");
        int hours=Integer.parseInt(value);if(hours<1 || hours>100)throw new RangeError("HORAS_FUERA_DE_RANGO: el limite permitido es de 1 a 100 horas");return hours;
    }
    public static int prompt(Properties p,String argument) {
        if(argument!=null)return parse(argument);
        int fallback=parse(p.getProperty("report.hours","24"));Console console=System.console();
        if(console==null)throw new RangeError("SIN_CONSOLA: indicar las horas como tercer argumento del JAR (1 a 100)");
        for(;;){String value=console.readLine("Ultimas horas a consultar (1-100) [%d]: ",fallback);if(value==null)throw new RangeError("CONSULTA_CANCELADA");if(value.trim().isEmpty())return fallback;try{return parse(value);}catch(IllegalArgumentException invalid){console.printf("Indicar solo un entero entre 1 y 100.\n");}}
    }
}
