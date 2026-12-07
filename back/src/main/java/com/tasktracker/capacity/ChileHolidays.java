package com.tasktracker.capacity;

import java.time.*;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;

/** Feriados de Chile calculados por regla para cualquier año desde 2023. Los que se fijan caso a caso
 * (elecciones, feriados extraordinarios) se agregan a mano en la aplicación. */
final class ChileHolidays {
    private static final Map<Integer,SortedMap<LocalDate,String>> CACHE=new ConcurrentHashMap<>();

    static boolean documented(int year){ return year>=2023; }

    static String label(LocalDate day,String region){
        if(region.equals("CL-AP")&&day.getMonthValue()==6&&day.getDayOfMonth()==7)return "Asalto y Toma del Morro de Arica";
        if(region.equals("CL-MA")&&day.getMonthValue()==9&&day.getDayOfMonth()==21)return "Feriado de Magallanes";
        return national(day.getYear()).get(day);
    }

    static SortedMap<LocalDate,String> national(int year){ return CACHE.computeIfAbsent(year,ChileHolidays::build); }

    private static SortedMap<LocalDate,String> build(int year){
        var days=new TreeMap<LocalDate,String>();
        days.put(LocalDate.of(year,1,1),"Año Nuevo");
        LocalDate easter=easter(year);
        days.put(easter.minusDays(2),"Viernes Santo");
        days.put(easter.minusDays(1),"Sábado Santo");
        days.put(LocalDate.of(year,5,1),"Día del Trabajo");
        days.put(LocalDate.of(year,5,21),"Glorias Navales");
        days.put(winterSolstice(year),"Pueblos Indígenas");                      // Ley 21.357
        days.put(nearestMonday(LocalDate.of(year,6,29)),"San Pedro y San Pablo"); // Ley 19.668
        days.put(LocalDate.of(year,7,16),"Virgen del Carmen");
        days.put(LocalDate.of(year,8,15),"Asunción de la Virgen");
        days.put(LocalDate.of(year,9,18),"Fiestas Patrias");
        days.put(LocalDate.of(year,9,19),"Glorias del Ejército");
        days.put(nearestMonday(LocalDate.of(year,10,12)),"Encuentro de Dos Mundos");
        LocalDate churches=LocalDate.of(year,10,31);                             // Ley 20.299
        if(churches.getDayOfWeek()==DayOfWeek.TUESDAY)churches=churches.minusDays(4);
        else if(churches.getDayOfWeek()==DayOfWeek.WEDNESDAY)churches=churches.plusDays(2);
        days.put(churches,"Iglesias Evangélicas");
        days.put(LocalDate.of(year,11,1),"Todos los Santos");
        days.put(LocalDate.of(year,12,8),"Inmaculada Concepción");
        days.put(LocalDate.of(year,12,25),"Navidad");
        // Interferiados por ley (20.215 y 20.983)
        LocalDate january=LocalDate.of(year,1,2),before=LocalDate.of(year,9,17),after=LocalDate.of(year,9,20);
        if(january.getDayOfWeek()==DayOfWeek.MONDAY)days.put(january,"Feriado adicional de Año Nuevo");
        if(before.getDayOfWeek()==DayOfWeek.MONDAY||before.getDayOfWeek()==DayOfWeek.FRIDAY)days.put(before,"Feriado adicional de Fiestas Patrias");
        if(after.getDayOfWeek()==DayOfWeek.FRIDAY)days.put(after,"Feriado adicional de Fiestas Patrias");
        return Collections.unmodifiableSortedMap(days);
    }

    /** Martes a jueves se adelanta al lunes; viernes se atrasa al lunes siguiente. */
    private static LocalDate nearestMonday(LocalDate day){
        return switch(day.getDayOfWeek()){
            case TUESDAY,WEDNESDAY,THURSDAY -> day.minusDays(day.getDayOfWeek().getValue()-1);
            case FRIDAY -> day.plusDays(3);
            default -> day;
        };
    }

    private static LocalDate easter(int year){
        int a=year%19,b=year/100,c=year%100,d=b/4,e=b%4,f=(b+8)/25,g=(b-f+1)/3,h=(19*a+b-d-g+15)%30;
        int i=c/4,k=c%4,l=(32+2*e+2*i-h-k)%7,m=(a+11*h+22*l)/451;
        return LocalDate.of(year,(h+l-7*m+114)/31,(h+l-7*m+114)%31+1);
    }

    /** Solsticio de invierno austral (Meeus, término medio; error de minutos) llevado a la fecha de Chile. */
    private static LocalDate winterSolstice(int year){
        double y=(year-2000)/1000.0;
        double julian=2451716.56767+365241.62603*y+0.00325*y*y+0.00888*y*y*y-0.00030*y*y*y*y;
        return Instant.ofEpochSecond(Math.round((julian-2440587.5)*86400)).atZone(CapacityService.CHILE).toLocalDate();
    }
}
