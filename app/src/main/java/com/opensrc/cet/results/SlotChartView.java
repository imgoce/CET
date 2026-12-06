package com.opensrc.cet.results;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.util.AttributeSet;
import android.util.TypedValue;
import android.view.View;

import androidx.annotation.Nullable;

import com.google.android.material.color.MaterialColors;

/**
 * 시간대별 그래프 (AG-6). 막대 = 불편 비율(왼쪽 축 0~100%), 점·선 = 온도 중앙값(오른쪽 축).
 * 값이 없는 시간대는 비워 두고 "--"만 적는다. 좌표와 라벨은 {@link SlotChartModel}이 만든다.
 */
public final class SlotChartView extends View {

    static final int COLOR_RATE = 0xFFEF6C00;
    static final int COLOR_TEMP = 0xFF1E6FD9;

    private final Paint barPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint linePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint pointPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint gridPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint axisTextPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint rateTextPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint tempTextPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF rect = new RectF();

    private SlotChartModel model;

    public SlotChartView(Context context) {
        this(context, null);
    }

    public SlotChartView(Context context, @Nullable AttributeSet attrs) {
        this(context, attrs, 0);
    }

    public SlotChartView(Context context, @Nullable AttributeSet attrs, int defStyleAttr) {
        super(context, attrs, defStyleAttr);
        int onSurface = MaterialColors.getColor(this, com.google.android.material.R.attr.colorOnSurfaceVariant);
        int outline = MaterialColors.getColor(this, com.google.android.material.R.attr.colorOutlineVariant);

        barPaint.setStyle(Paint.Style.FILL);
        barPaint.setColor(COLOR_RATE);
        barPaint.setAlpha(200);
        linePaint.setStyle(Paint.Style.STROKE);
        linePaint.setColor(COLOR_TEMP);
        linePaint.setStrokeWidth(dp(2));
        pointPaint.setStyle(Paint.Style.FILL);
        pointPaint.setColor(COLOR_TEMP);
        gridPaint.setStyle(Paint.Style.STROKE);
        gridPaint.setColor(outline);
        gridPaint.setStrokeWidth(dp(1));

        axisTextPaint.setColor(onSurface);
        axisTextPaint.setTextSize(sp(11));
        rateTextPaint.setColor(COLOR_RATE);
        rateTextPaint.setTextSize(sp(11));
        rateTextPaint.setTextAlign(Paint.Align.CENTER);
        rateTextPaint.setFakeBoldText(true);
        tempTextPaint.setColor(COLOR_TEMP);
        tempTextPaint.setTextSize(sp(11));
        tempTextPaint.setTextAlign(Paint.Align.CENTER);
        tempTextPaint.setFakeBoldText(true);
    }

    public void setModel(SlotChartModel model) {
        this.model = model;
        setContentDescription(model == null ? null : model.contentDescription());
        invalidate();
    }

    @Override
    protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
        int width = MeasureSpec.getSize(widthMeasureSpec);
        int height = resolveSize((int) dp(240), heightMeasureSpec);
        setMeasuredDimension(width, height);
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        if (model == null || model.points.isEmpty()) {
            return;
        }
        float w = getWidth();
        float h = getHeight();
        float legendBottom = dp(16);
        float left = dp(40);
        float right = w - dp(44);
        float top = legendBottom + dp(22);
        float bottom = h - dp(26);
        float plotH = bottom - top;

        drawLegend(canvas, left);

        // 왼쪽 축: 불편 비율 0·50·100%
        axisTextPaint.setTextAlign(Paint.Align.RIGHT);
        for (int pct = 0; pct <= 100; pct += 50) {
            float y = bottom - plotH * pct / 100f;
            canvas.drawLine(left, y, right, y, gridPaint);
            canvas.drawText(pct + "%", left - dp(6), y + dp(4), axisTextPaint);
        }
        // 오른쪽 축: 온도 범위
        if (model.tempAxisMin != null) {
            axisTextPaint.setTextAlign(Paint.Align.LEFT);
            canvas.drawText(ResultText.temperature(model.tempAxisMax), right + dp(6), top + dp(4), axisTextPaint);
            canvas.drawText(ResultText.temperature(model.tempAxisMin), right + dp(6), bottom + dp(4), axisTextPaint);
        }

        int n = model.points.size();
        float slotW = (right - left) / n;
        float barW = slotW * 0.34f;
        float[] px = new float[n];
        float[] py = new float[n];

        for (int i = 0; i < n; i++) {
            SlotChartModel.Point p = model.points.get(i);
            float cx = left + slotW * (i + 0.5f);
            float barCx = cx - slotW * 0.14f;
            px[i] = cx + slotW * 0.2f;

            axisTextPaint.setTextAlign(Paint.Align.CENTER);
            canvas.drawText(p.slotLabel, cx, h - dp(8), axisTextPaint);

            if (p.rateFraction != null) {
                float barTop = bottom - (float) (plotH * p.rateFraction);
                rect.set(barCx - barW / 2f, barTop, barCx + barW / 2f, bottom);
                canvas.drawRect(rect, barPaint);
                canvas.drawText(p.rateLabel, barCx, barTop - dp(4), rateTextPaint);
            }
            if (p.tempFraction != null) {
                py[i] = bottom - (float) (plotH * p.tempFraction);
            }
            if (p.rateFraction == null && p.tempFraction == null) {
                // 빈 구간
                canvas.drawText(ResultText.EMPTY, cx, bottom - dp(6), axisTextPaint);
            }
        }
        for (int i = 0; i < n; i++) {
            if (model.connectsToNext(i)) {
                canvas.drawLine(px[i], py[i], px[i + 1], py[i + 1], linePaint);
            }
        }
        for (int i = 0; i < n; i++) {
            SlotChartModel.Point p = model.points.get(i);
            if (p.tempFraction != null) {
                canvas.drawCircle(px[i], py[i], dp(4), pointPaint);
                canvas.drawText(p.tempLabel, px[i], py[i] - dp(8), tempTextPaint);
            }
        }
    }

    private void drawLegend(Canvas canvas, float left) {
        float y = dp(12);
        float box = dp(10);
        rect.set(left, y - box, left + box, y);
        canvas.drawRect(rect, barPaint);
        axisTextPaint.setTextAlign(Paint.Align.LEFT);
        String rateLegend = "불편 비율 (왼쪽)";
        canvas.drawText(rateLegend, left + box + dp(4), y, axisTextPaint);

        float x = left + box + dp(4) + axisTextPaint.measureText(rateLegend) + dp(16);
        canvas.drawCircle(x + dp(5), y - box / 2f, dp(4), pointPaint);
        canvas.drawText("온도 중앙값 (오른쪽)", x + dp(14), y, axisTextPaint);
    }

    private float dp(float value) {
        return TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, value, getResources().getDisplayMetrics());
    }

    private float sp(float value) {
        return TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, value, getResources().getDisplayMetrics());
    }
}
