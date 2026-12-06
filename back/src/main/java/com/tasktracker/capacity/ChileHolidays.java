package com.tasktracker.capacity;

import java.time.LocalDate;
import java.util.Map;

/** National dates checked against DGAC AIP Chile Vol I GEN 2.1-3 (26 Nov 2026);
 * fixed dates are carried forward; exceptions and new official dates can be added
 * per region in the capacity calendar, without treating unverified years as final. */
final class ChileHolidays {
    private static final Map<String,String> FIXED=Map.ofEntries(
        Map.entry("01-01","Año Nuevo"),Map.entry("05-01","Día del Trabajo"),
        Map.entry("05-21","Glorias Navales"),Map.entry("07-16","Virgen del Carmen"),
        Map.entry("08-15","Asunción"),Map.entry("09-18","Fiestas Patrias"),
        Map.entry("09-19","Glorias del Ejército"),Map.entry("11-01","Todos los Santos"),
        Map.entry("12-08","Inmaculada Concepción"),Map.entry("12-25","Navidad"));
    private static final Map<String,String> MOVABLE=Map.ofEntries(
        Map.entry("2026-04-03","Viernes Santo"),Map.entry("2026-04-04","Sábado Santo"),
        Map.entry("2026-06-21","Pueblos Indígenas"),Map.entry("2026-06-29","San Pedro y San Pablo"),
        Map.entry("2026-10-12","Encuentro de Dos Mundos"),Map.entry("2026-10-31","Iglesias Evangélicas"),
        Map.entry("2027-03-26","Viernes Santo"),Map.entry("2027-03-27","Sábado Santo"),
        Map.entry("2027-06-21","Pueblos Indígenas"),Map.entry("2027-06-28","San Pedro y San Pablo"),
        Map.entry("2027-10-11","Encuentro de Dos Mundos"),Map.entry("2027-10-31","Iglesias Evangélicas"));
    static boolean documented(int year){ return year==2026||year==2027; }
    static String label(LocalDate day,String region){
        String s=day.toString(), key=s.substring(5);
        if(key.equals("06-07")&&region.equals("CL-AP"))return "Feriado de Arica y Parinacota";
        if(key.equals("09-21")&&region.equals("CL-MA"))return "Feriado de Magallanes";
        return FIXED.getOrDefault(key,MOVABLE.get(s));
    }
}
