package com.neu.entities.chart;

import com.github.mikephil.charting.data.LineDataSet;
import com.github.mikephil.charting.interfaces.datasets.ILineDataSet;

public interface MyILineDataSet extends ILineDataSet {
    MyLineDataSet.Mode getMyMode();
}
