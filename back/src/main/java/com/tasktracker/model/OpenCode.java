package com.tasktracker.model;

import com.fasterxml.jackson.annotation.JsonValue;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Function;

/** Estado o clasificación ampliable: los valores de fábrica tienen lógica propia y desde Configuración se agregan otros.
 * Hay una sola instancia por código, así que se pueden comparar con ==. */
public abstract class OpenCode {
    private static final Map<Class<?>,Map<String,OpenCode>> INSTANCES=new ConcurrentHashMap<>();
    private static final Map<Class<?>,Set<String>> BUILTIN=new ConcurrentHashMap<>();
    private static final Map<Class<?>,Map<String,Integer>> CATALOG=new ConcurrentHashMap<>();
    private final String code;
    protected OpenCode(String code){this.code=code;}

    protected static <T extends OpenCode> T builtin(Class<T> type,String code,Function<String,T> create){
        var codes=BUILTIN.computeIfAbsent(type,k->Collections.synchronizedSet(new LinkedHashSet<>()));
        codes.add(code);
        return of(type,code,create);
    }
    /** Sin validar: para leer lo que ya está guardado. */
    protected static <T extends OpenCode> T of(Class<T> type,String code,Function<String,T> create){
        return type.cast(INSTANCES.computeIfAbsent(type,k->new ConcurrentHashMap<>()).computeIfAbsent(code,create::apply));
    }
    /** Para lo que llega de fuera: solo valores de fábrica o definidos en Configuración. */
    protected static <T extends OpenCode> T parse(Class<T> type,String code,Function<String,T> create){
        if(code==null||!BUILTIN.getOrDefault(type,Set.of()).contains(code)&&!CATALOG.getOrDefault(type,Map.of()).containsKey(code))
            throw new IllegalArgumentException("Valor no válido: '"+code+"'");
        return of(type,code,create);
    }
    protected static <T extends OpenCode> List<T> builtins(Class<T> type){
        return BUILTIN.get(type).stream().map(code->type.cast(INSTANCES.get(type).get(code))).toList();
    }
    /** Códigos vigentes en el mantenedor, con su orden. */
    public static void register(Class<? extends OpenCode> type,Map<String,Integer> codes){CATALOG.put(type,Map.copyOf(codes));}

    @JsonValue public String name(){return code;}
    public boolean isCustom(){return !BUILTIN.getOrDefault(getClass(),Set.of()).contains(code);}
    public int rank(){
        Integer order=CATALOG.getOrDefault(getClass(),Map.of()).get(code);
        if(order!=null)return order;
        int i=1;for(String known:BUILTIN.getOrDefault(getClass(),Set.of())){if(known.equals(code))return i;i++;}
        return i;
    }
    @Override public String toString(){return code;}
}
