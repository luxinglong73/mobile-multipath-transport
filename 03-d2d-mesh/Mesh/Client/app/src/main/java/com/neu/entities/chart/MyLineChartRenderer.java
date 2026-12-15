package com.neu.entities.chart;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import androidx.annotation.NonNull;
import com.github.mikephil.charting.animation.ChartAnimator;
import com.github.mikephil.charting.data.Entry;
import com.github.mikephil.charting.data.LineData;
import com.github.mikephil.charting.interfaces.dataprovider.LineDataProvider;
import com.github.mikephil.charting.interfaces.datasets.ILineDataSet;
import com.github.mikephil.charting.renderer.LineChartRenderer;
import com.github.mikephil.charting.utils.Transformer;
import com.github.mikephil.charting.utils.ViewPortHandler;

import java.lang.ref.WeakReference;

public class MyLineChartRenderer extends LineChartRenderer {

    public MyLineChartRenderer(LineDataProvider chart, ChartAnimator animator,
                             ViewPortHandler viewPortHandler) {
        super(chart,animator, viewPortHandler);
    }


    @Override
    public void drawData(Canvas c) {

        int width = (int) mViewPortHandler.getChartWidth();
        int height = (int) mViewPortHandler.getChartHeight();

        Bitmap drawBitmap = mDrawBitmap == null ? null : mDrawBitmap.get();

        if (drawBitmap == null
                || (drawBitmap.getWidth() != width)
                || (drawBitmap.getHeight() != height)) {

            if (width > 0 && height > 0) {
                drawBitmap = Bitmap.createBitmap(width, height, mBitmapConfig);
                mDrawBitmap = new WeakReference<>(drawBitmap);
                mBitmapCanvas = new Canvas(drawBitmap);
            } else
                return;
        }

        drawBitmap.eraseColor(Color.TRANSPARENT);

        LineData lineData = mChart.getLineData();

        for (ILineDataSet set : lineData.getDataSets()) {

            if (set.isVisible())
                drawDataSet(c, set);
        }

        c.drawBitmap(drawBitmap, 0, 0, mRenderPaint);
    }


    protected void drawDataSet(Canvas c, MyILineDataSet dataSet) {

        if (dataSet.getEntryCount() < 1)
            return;

        mRenderPaint.setStrokeWidth(dataSet.getLineWidth());
        mRenderPaint.setPathEffect(dataSet.getDashPathEffect());

        switch (dataSet.getMyMode()) {
            default:
            case LINEAR:
            case STEPPED:
                drawLinear(c, dataSet);
                break;

            case CUBIC_BEZIER:
                drawCubicBezier(dataSet);
                break;

            case HORIZONTAL_BEZIER:
                drawHorizontalBezier(dataSet);
                break;
            case LINEAR_DISCONNECT_ZERO:
//                drawLinearDisConnectZero(c,dataSet);
                break;
        }

        mRenderPaint.setPathEffect(null);
    }


//    private void drawLinearDisConnectZero(Canvas c, @NonNull ILineDataSet dataSet) {
//
//        int entryCount = dataSet.getEntryCount();
//
//        final int pointsPerEntryPair = 2;
//
//        Transformer trans = mChart.getTransformer(dataSet.getAxisDependency());
//
//        float phaseY = mAnimator.getPhaseY();
//
//        mRenderPaint.setStyle(Paint.Style.STROKE);
//
//        Canvas canvas = c;
//
//        mXBounds.set(mChart, dataSet);
//
//        // if drawing filled is enabled
//        //        if (dataSet.isDrawFilledEnabled() && entryCount > 0) {
//        //            drawLinearFill(c, dataSet, trans, mXBounds);
//        //        }
//
//        // more than 1 color
//        if (dataSet.getColors().size() > 1) {
//
//            if (mLineBuffer.length <= pointsPerEntryPair * 2)
//                mLineBuffer = new float[pointsPerEntryPair * 4];
//
//            for (int j = mXBounds.min; j <= mXBounds.range + mXBounds.min; j++) {
//
//                Entry e = dataSet.getEntryForIndex(j);
//                if (e == null) continue;
//
//                mLineBuffer[0] = e.getX();
//                mLineBuffer[1] = e.getY() * phaseY;
//
//                if (j < mXBounds.max) {
//
//                    e = dataSet.getEntryForIndex(j + 1);
//
//                    if (e == null) break;
//
//
//                    mLineBuffer[2] = e.getX();
//                    mLineBuffer[3] = e.getY() * phaseY;
//
//
//                } else {
//                    mLineBuffer[2] = mLineBuffer[0];
//                    mLineBuffer[3] = mLineBuffer[1];
//                }
//
//                trans.pointValuesToPixel(mLineBuffer);
//
//                if (!mViewPortHandler.isInBoundsRight(mLineBuffer[0]))
//                    break;
//
//                // make sure the lines don't do shitty things outside
//                // bounds
//                if (!mViewPortHandler.isInBoundsLeft(mLineBuffer[2])
//                        || (!mViewPortHandler.isInBoundsTop(mLineBuffer[1]) && !mViewPortHandler
//                        .isInBoundsBottom(mLineBuffer[3])))
//                    continue;
//
//                // get the color that is set for this line-segment
//                mRenderPaint.setColor(dataSet.getColor(j));
//
//                canvas.drawLines(mLineBuffer, 0, pointsPerEntryPair * 2, mRenderPaint);
//            }
//
//        } else { // only one color per dataset
//
//            if (mLineBuffer.length < Math.max((entryCount) * pointsPerEntryPair, pointsPerEntryPair) * 2)
//                mLineBuffer = new float[Math.max((entryCount) * pointsPerEntryPair, pointsPerEntryPair) * 4];
//
//            Entry e1, e2;
//
//            e1 = dataSet.getEntryForIndex(mXBounds.min);
//
//            if (e1 != null) {
//
//
//                int j = 0;
//                for (int x = mXBounds.min; x <= mXBounds.range + mXBounds.min; x++) {
//
//                    e1 = dataSet.getEntryForIndex(x == 0 ? 0 : (x - 1));
//                    e2 = dataSet.getEntryForIndex(x);
//
//                    //实现这个效果重点就是这行代码
//                    if (e1.getY()==0||e2.getY()==0) continue;
//                    if (e1 == null || e2 == null) continue;
//
//                    mLineBuffer[j++] = e1.getX();
//                    mLineBuffer[j++] = e1.getY() * phaseY;
//
//
//
//                    mLineBuffer[j++] = e2.getX();
//                    mLineBuffer[j++] = e2.getY() * phaseY;
//                }
//
//                if (j > 0) {
//                    trans.pointValuesToPixel(mLineBuffer);
//
//                    final int size = Math.max((mXBounds.range + 1) * pointsPerEntryPair, pointsPerEntryPair) * 2;
//
//                    mRenderPaint.setColor(dataSet.getColor());
//
//                    canvas.drawLines(mLineBuffer, 0, size, mRenderPaint);
//
//                }
//            }
//        }
//
//        mRenderPaint.setPathEffect(null);
//
//
//    }



}
