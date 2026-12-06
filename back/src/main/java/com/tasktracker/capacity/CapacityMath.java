package com.tasktracker.capacity;

import java.time.*;
import java.time.temporal.TemporalAdjusters;
import java.util.*;
import java.util.stream.IntStream;

/** Civil dates in Chile. Use integer minutes and stable largest-remainder rounding. */
public final class CapacityMath {
    private CapacityMath() {}
    public record Span(int start,int end) {}
    public static LocalDate monday(LocalDate date) {
        return date.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY));
    }
    public static int unavailable(int workingMinutes,List<Span> absences) {
        var spans=absences.stream().sorted(Comparator.comparingInt(Span::start)).toList();
        int used=0,end=0;
        for(var span:spans){
            int a=Math.min(workingMinutes,Math.max(0,span.start()));
            int b=Math.min(workingMinutes,Math.max(a,span.end()));
            if(b>end){used+=b-Math.max(a,end); end=b;}
        }
        return used;
    }
    public static int[] proportional(int total,int[] weights) {
        long sum=Arrays.stream(weights).asLongStream().sum();
        int[] out=new int[weights.length];
        if(total==0||sum==0)return out;
        long[] remainders=new long[weights.length];
        for(int i=0;i<weights.length;i++){
            long ideal=(long)total*weights[i]; out[i]=(int)(ideal/sum); remainders[i]=ideal%sum;
        }
        var order=IntStream.range(0,weights.length).boxed()
            .sorted(Comparator.<Integer>comparingLong(i->remainders[i]).reversed().thenComparingInt(i->i)).toList();
        int floor=Arrays.stream(out).sum();
        for(int j=0;j<total-floor;j++)out[order.get(j)]++;
        return out;
    }
    public static int[] assignmentMinutes(int available,int[] percentages) {
        int total=Arrays.stream(percentages).sum();
        return proportional((available*total+50)/100,percentages);
    }
}
