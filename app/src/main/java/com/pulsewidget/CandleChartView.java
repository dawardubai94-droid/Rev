package com.pulsewidget;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.view.View;

import java.util.ArrayList;
import java.util.List;

final class CandleChartView extends View {
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private List<SmartApiClient.Candle> candles = new ArrayList<>();

    CandleChartView(Context context) {
        super(context);
        setBackgroundColor(Color.rgb(249, 250, 252));
    }

    void setCandles(List<SmartApiClient.Candle> values) {
        candles = new ArrayList<>(values);
        invalidate();
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        float left = dp(12);
        float right = getWidth() - dp(12);
        float top = dp(14);
        float bottom = getHeight() - dp(24);
        if (candles.isEmpty() || right <= left || bottom <= top) {
            paint.setColor(Color.GRAY);
            paint.setTextSize(dp(13));
            canvas.drawText("Waiting for one-minute candles…", left, top + dp(20), paint);
            return;
        }

        int first = Math.max(0, candles.size() - 60);
        List<SmartApiClient.Candle> visible = candles.subList(first, candles.size());
        double min = Double.MAX_VALUE;
        double max = -Double.MAX_VALUE;
        for (SmartApiClient.Candle candle : visible) {
            min = Math.min(min, candle.low);
            max = Math.max(max, candle.high);
        }
        if (max <= min) {
            max = min + 1;
        }
        float chartHeight = bottom - top;
        float step = (right - left) / visible.size();
        float candleWidth = Math.max(dp(2), step * 0.62f);

        paint.setStrokeWidth(dp(1));
        paint.setColor(Color.rgb(225, 229, 235));
        for (int i = 0; i <= 3; i++) {
            float y = top + chartHeight * i / 3f;
            canvas.drawLine(left, y, right, y, paint);
        }

        for (int i = 0; i < visible.size(); i++) {
            SmartApiClient.Candle candle = visible.get(i);
            float x = left + step * (i + 0.5f);
            float highY = toY(candle.high, min, max, top, chartHeight);
            float lowY = toY(candle.low, min, max, top, chartHeight);
            float openY = toY(candle.open, min, max, top, chartHeight);
            float closeY = toY(candle.close, min, max, top, chartHeight);
            paint.setColor(candle.close >= candle.open
                    ? Color.rgb(24, 145, 100) : Color.rgb(192, 62, 62));
            paint.setStrokeWidth(dp(1));
            canvas.drawLine(x, highY, x, lowY, paint);
            float bodyTop = Math.min(openY, closeY);
            float bodyBottom = Math.max(openY, closeY);
            if (bodyBottom - bodyTop < dp(1)) {
                bodyBottom = bodyTop + dp(1);
            }
            canvas.drawRect(x - candleWidth / 2, bodyTop,
                    x + candleWidth / 2, bodyBottom, paint);
        }
    }

    private float toY(double value, double min, double max, float top, float height) {
        return top + (float) ((max - value) / (max - min)) * height;
    }

    private float dp(int value) {
        return value * getResources().getDisplayMetrics().density;
    }
}
