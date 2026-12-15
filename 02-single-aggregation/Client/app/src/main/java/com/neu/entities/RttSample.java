package com.neu.entities;
import java.util.Locale;
public final class RttSample {
    public static float fresh(float value, long updated, long now) {
        return updated == 0 || now-updated > 3000000000L || now < updated ? Float.NaN : value;
    }
    public static float minimum(float a, float b) {
        return Float.isNaN(a) ? b : Float.isNaN(b) ? a : Math.min(a,b);
    }
    public static String display(float value) {
        return Float.isNaN(value) ? "无新样本" : String.format(Locale.CHINA,"%.2f ms",value);
    }
}
