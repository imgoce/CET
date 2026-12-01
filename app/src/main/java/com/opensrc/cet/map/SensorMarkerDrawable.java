package com.opensrc.cet.map;

import android.content.res.Resources;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.ColorFilter;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PixelFormat;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.util.TypedValue;

/**
 * 센서 마커 그림 (SM-2·SM-3-1·EX-7).
 * <ul>
 *   <li>원 색: 연구실 센서 파랑, 수업용(오픈소스) 센서 주황</li>
 *   <li>노란 별: 음영지역 보너스</li>
 *   <li>흐린 원 + '장기 미수신' 꼬리표: 24시간 넘게 측정 없음</li>
 *   <li>굵은 테두리: 현재 선택한 지점</li>
 * </ul>
 */
final class SensorMarkerDrawable extends Drawable {

    static final int COLOR_LAB = 0xFF1E6FD9;
    static final int COLOR_COURSE = 0xFFF2780C;
    static final int COLOR_SHADOW_STAR = 0xFFFFC107;
    static final int COLOR_STALE_TAG = 0xFF616161;
    static final int COLOR_SELECTED_RING = 0xFF212121;

    private static final String STALE_TEXT = "장기 미수신";

    private final String number;
    private final int fill;
    private final boolean shadow;
    private final boolean stale;
    private final boolean selected;

    private final float circleRadius;
    private final float ringWidth;
    private final float starRadius;
    private final float tagHeight;
    private final float tagGap;
    private final float tagPadding;
    private final int width;
    private final int height;
    private final float circleCx;
    private final float circleCy;

    private final Paint fillPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint strokePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint numberPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint starPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint tagPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint tagTextPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private int alpha = 255;

    SensorMarkerDrawable(Resources res, int sensorNo, boolean courseSensor, boolean shadow,
                         boolean stale, boolean selected) {
        this.number = SensorMarkers.shortNumber(sensorNo);
        this.fill = courseSensor ? COLOR_COURSE : COLOR_LAB;
        this.shadow = shadow;
        this.stale = stale;
        this.selected = selected;

        circleRadius = dp(res, 15);
        ringWidth = dp(res, selected ? 3.5f : 2);
        starRadius = dp(res, 8);
        tagHeight = dp(res, 16);
        tagGap = dp(res, 2);
        tagPadding = dp(res, 5);

        numberPaint.setColor(Color.WHITE);
        numberPaint.setTextAlign(Paint.Align.CENTER);
        numberPaint.setTextSize(sp(res, 12));
        numberPaint.setTypeface(Typeface.DEFAULT_BOLD);

        tagTextPaint.setColor(Color.WHITE);
        tagTextPaint.setTextAlign(Paint.Align.CENTER);
        tagTextPaint.setTextSize(sp(res, 10));
        tagTextPaint.setTypeface(Typeface.DEFAULT_BOLD);

        float tagWidth = stale ? tagTextPaint.measureText(STALE_TEXT) + tagPadding * 2 : 0;
        // 오른쪽 위 별이 원 밖으로 나가므로 여유를 둔다
        float circleBox = (circleRadius + ringWidth) * 2 + starRadius;
        width = (int) Math.ceil(Math.max(circleBox, tagWidth));
        circleCx = width / 2f;
        circleCy = starRadius / 2f + circleRadius + ringWidth;
        float bottom = circleCy + circleRadius + ringWidth + (stale ? tagGap + tagHeight : 0);
        height = (int) Math.ceil(bottom);

        fillPaint.setStyle(Paint.Style.FILL);
        strokePaint.setStyle(Paint.Style.STROKE);
        starPaint.setStyle(Paint.Style.FILL);
        tagPaint.setStyle(Paint.Style.FILL);
        tagPaint.setColor(COLOR_STALE_TAG);
    }

    /** 원의 중심이 지도 좌표에 오도록 osmdroid Marker.setAnchor 에 넘길 세로 비율 */
    float anchorV() {
        return circleCy / height;
    }

    float anchorU() {
        return circleCx / width;
    }

    @Override
    public void draw(Canvas canvas) {
        float left = getBounds().left;
        float top = getBounds().top;
        float cx = left + circleCx;
        float cy = top + circleCy;

        // 원: 장기 미수신이면 흐리게
        fillPaint.setColor(fill);
        fillPaint.setAlpha(scaled(stale ? 110 : 255));
        canvas.drawCircle(cx, cy, circleRadius, fillPaint);

        strokePaint.setStrokeWidth(ringWidth);
        strokePaint.setColor(selected ? COLOR_SELECTED_RING : Color.WHITE);
        strokePaint.setAlpha(scaled(255));
        canvas.drawCircle(cx, cy, circleRadius, strokePaint);

        numberPaint.setAlpha(scaled(255));
        float textY = cy - (numberPaint.descent() + numberPaint.ascent()) / 2f;
        canvas.drawText(number, cx, textY, numberPaint);

        if (shadow) {
            float sx = cx + circleRadius * 0.75f;
            float sy = cy - circleRadius * 0.75f;
            starPaint.setColor(COLOR_SHADOW_STAR);
            starPaint.setAlpha(scaled(255));
            canvas.drawPath(star(sx, sy, starRadius, starRadius * 0.45f), starPaint);
            strokePaint.setStrokeWidth(starRadius * 0.18f);
            strokePaint.setColor(Color.WHITE);
            strokePaint.setAlpha(scaled(255));
            canvas.drawPath(star(sx, sy, starRadius, starRadius * 0.45f), strokePaint);
        }

        if (stale) {
            float tagWidth = tagTextPaint.measureText(STALE_TEXT) + tagPadding * 2;
            float tagTop = cy + circleRadius + ringWidth + tagGap;
            RectF tag = new RectF(cx - tagWidth / 2f, tagTop, cx + tagWidth / 2f, tagTop + tagHeight);
            tagPaint.setAlpha(scaled(230));
            canvas.drawRoundRect(tag, tagHeight / 2f, tagHeight / 2f, tagPaint);
            tagTextPaint.setAlpha(scaled(255));
            float ty = tag.centerY() - (tagTextPaint.descent() + tagTextPaint.ascent()) / 2f;
            canvas.drawText(STALE_TEXT, cx, ty, tagTextPaint);
        }
    }

    private static Path star(float cx, float cy, float outer, float inner) {
        Path path = new Path();
        for (int i = 0; i < 10; i++) {
            double angle = Math.PI / 2 + i * Math.PI / 5;
            float r = i % 2 == 0 ? outer : inner;
            float x = (float) (cx + r * Math.cos(angle));
            float y = (float) (cy - r * Math.sin(angle));
            if (i == 0) {
                path.moveTo(x, y);
            } else {
                path.lineTo(x, y);
            }
        }
        path.close();
        return path;
    }

    private int scaled(int value) {
        return value * alpha / 255;
    }

    @Override
    public int getIntrinsicWidth() {
        return width;
    }

    @Override
    public int getIntrinsicHeight() {
        return height;
    }

    @Override
    public void setAlpha(int alpha) {
        this.alpha = alpha;
        invalidateSelf();
    }

    @Override
    public void setColorFilter(ColorFilter colorFilter) {
        fillPaint.setColorFilter(colorFilter);
        invalidateSelf();
    }

    @Override
    @SuppressWarnings("deprecation")
    public int getOpacity() {
        return PixelFormat.TRANSLUCENT;
    }

    private static float dp(Resources res, float value) {
        return TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, value, res.getDisplayMetrics());
    }

    private static float sp(Resources res, float value) {
        return TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, value, res.getDisplayMetrics());
    }
}
