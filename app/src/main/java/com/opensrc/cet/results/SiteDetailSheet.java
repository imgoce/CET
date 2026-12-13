package com.opensrc.cet.results;

import android.content.Context;
import android.graphics.Typeface;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.LayoutInflater;
import android.view.View;
import android.widget.TableLayout;
import android.widget.TableRow;
import android.widget.TextView;

import com.google.android.material.bottomsheet.BottomSheetBehavior;
import com.google.android.material.bottomsheet.BottomSheetDialog;
import com.opensrc.cet.ActionButtonStyle;
import com.opensrc.cet.R;
import com.opensrc.cet.SystemBars;
import com.opensrc.cet.analysis.SiteAggregator.SiteSlot;
import com.opensrc.cet.data.Issue;

import java.time.LocalDate;

/**
 * 지점 상세 (AG-5·AG-6). 시간대별 온습도 중앙값·표본 수, 응답 수, 불편 비율, 판정을 표로,
 * 온도와 불편 비율을 그래프로 보여준다. 목록과 같은 집계 결과(SiteGroup)를 받는다.
 */
final class SiteDetailSheet {

    private SiteDetailSheet() {
    }

    static BottomSheetDialog show(SiteResultsActivity activity, SiteResults.SiteGroup group, LocalDate asOfDate) {
        BottomSheetDialog dialog = new BottomSheetDialog(activity);
        View view = LayoutInflater.from(activity).inflate(R.layout.sheet_site_detail, null, false);

        ((TextView) view.findViewById(R.id.detail_title)).setText(SiteResultsActivity.siteTitle(group.sensorNo));
        ((TextView) view.findViewById(R.id.detail_period)).setText(ResultText.period(asOfDate));
        View close = view.findViewById(R.id.detail_close);
        ActionButtonStyle.apply(close, ActionButtonStyle.Tone.OUTLINE, 14);
        close.setOnClickListener(v -> dialog.dismiss());
        fillTable(activity, view.findViewById(R.id.detail_table), group);
        ((SlotChartView) view.findViewById(R.id.detail_chart)).setModel(SlotChartModel.of(group.slots));

        dialog.setContentView(view);
        BottomSheetBehavior<?> behavior = dialog.getBehavior();
        behavior.setMaxHeight(SystemBars.heightBelowCamera(activity.getWindow()));
        behavior.setState(BottomSheetBehavior.STATE_EXPANDED);
        behavior.setSkipCollapsed(true);
        dialog.show();
        return dialog;
    }

    /** 행 = 항목, 열 = 시간대 (휴대폰 폭에 맞게 시간대를 가로로 둔다) */
    private static void fillTable(Context context, TableLayout table, SiteResults.SiteGroup group) {
        table.removeAllViews();
        TableRow header = new TableRow(context);
        header.setBackgroundColor(context.getColor(R.color.results_blush));
        header.addView(cell(context, "", true, Gravity.START));
        for (SiteSlot<Issue> slot : group.slots) {
            header.addView(cell(context, ResultText.slot(slot.slotStartHour), true, Gravity.CENTER));
        }
        table.addView(header);

        addRow(context, table, "온도 중앙값", group, Row.TEMP);
        addRow(context, table, "온도 표본", group, Row.TEMP_N);
        addRow(context, table, "습도 중앙값", group, Row.HUMIDITY);
        addRow(context, table, "습도 표본", group, Row.HUMIDITY_N);
        addRow(context, table, "응답 수", group, Row.RESPONSES);
        addRow(context, table, "불편 비율", group, Row.RATE);
        addRow(context, table, "판정", group, Row.STATUS);
        addRow(context, table, "주요 불편", group, Row.ISSUES);
    }

    private enum Row { TEMP, TEMP_N, HUMIDITY, HUMIDITY_N, RESPONSES, RATE, STATUS, ISSUES }

    private static void addRow(Context context, TableLayout table, String label,
                               SiteResults.SiteGroup group, Row row) {
        TableRow tableRow = new TableRow(context);
        if (row.ordinal() % 2 == 0) {
            tableRow.setBackgroundColor(context.getColor(R.color.cbnu_paper));
        }
        tableRow.addView(cell(context, label, true, Gravity.START));
        for (SiteSlot<Issue> slot : group.slots) {
            TextView value = cell(context, value(slot, row), row == Row.STATUS, Gravity.CENTER);
            if (row == Row.STATUS) SiteResultsActivity.styleStatus(value, slot.status);
            tableRow.addView(value);
        }
        table.addView(tableRow);
    }

    private static String value(SiteSlot<Issue> slot, Row row) {
        switch (row) {
            case TEMP:
                return ResultText.temperature(slot.tempMedian);
            case TEMP_N:
                return String.valueOf(slot.tempN);
            case HUMIDITY:
                return ResultText.humidity(slot.humidityMedian);
            case HUMIDITY_N:
                return String.valueOf(slot.humidityN);
            case RESPONSES:
                return String.valueOf(slot.responseN);
            case RATE:
                return ResultText.rate(slot.discomfortRate);
            case STATUS:
                return ResultText.status(slot.status);
            default:
                String issues = ResultText.topIssues(slot.topIssues);
                return issues.isEmpty() ? ResultText.EMPTY : issues.replace(" · ", "\n");
        }
    }

    private static TextView cell(Context context, String text, boolean bold, int gravity) {
        TextView tv = new TextView(context);
        tv.setText(text);
        tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
        tv.setTextColor(context.getColor(bold ? R.color.cbnu_ink : R.color.cbnu_muted));
        tv.setGravity(gravity);
        tv.setMinWidth(SiteResultsActivity.dp(context, 90));
        int h = SiteResultsActivity.dp(context, 6);
        int v = SiteResultsActivity.dp(context, 7);
        tv.setPadding(h, v, h, v);
        if (bold) {
            tv.setTypeface(tv.getTypeface(), Typeface.BOLD);
        }
        return tv;
    }

}
