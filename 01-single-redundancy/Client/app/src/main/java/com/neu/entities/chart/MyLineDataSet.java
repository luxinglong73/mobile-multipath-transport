package com.neu.entities.chart;

import com.github.mikephil.charting.data.Entry;
import com.github.mikephil.charting.data.LineDataSet;

import java.util.List;

public class MyLineDataSet extends LineDataSet {
    public MyLineDataSet(List<Entry> yVals, String label){
        super(yVals, label);
    }

    public enum Mode {
        LINEAR_DISCONNECT_ZERO,
        LINEAR,
        STEPPED,
        CUBIC_BEZIER,
        HORIZONTAL_BEZIER
    }


}
