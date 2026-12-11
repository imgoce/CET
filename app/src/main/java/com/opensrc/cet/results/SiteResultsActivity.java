package com.opensrc.cet.results;

import android.content.Context;
import android.content.Intent;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.util.TypedValue;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.activity.EdgeToEdge;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.view.ViewCompat;

import com.google.android.material.materialswitch.MaterialSwitch;
import com.opensrc.cet.ActionButtonStyle;
import com.opensrc.cet.AppServices;
import com.opensrc.cet.R;
import com.opensrc.cet.SystemBars;
import com.opensrc.cet.analysis.SiteAggregator.SiteSlot;
import com.opensrc.cet.analysis.SiteAggregator.Status;
import com.opensrc.cet.data.AnalysisInputs;
import com.opensrc.cet.data.Issue;
import com.opensrc.cet.db.TeamDbResult;
import com.opensrc.cet.map.SensorMarkers;

import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * 환경 개선 결과 화면 (② 이승찬, AG-4). 지점별 8개 시간대(r4, 00~24시)의 판정·응답 수·불편 비율·상위 불편 항목.
 * 센서별 요약을 펼치고 시간대별 상세 표와 그래프(AG-5·AG-6)를 열 수 있다.
 *
 * <p>③ getAnalysisInputs → ④ aggregateSites → 화면. 조회에 실패하면 0건으로 보이지 않게
 * 실패 안내와 다시 시도 버튼을 띄운다 (계약서 §12: 0건과 조회 실패를 구분).
 */
public class SiteResultsActivity extends AppCompatActivity {

    /** 입력(선택): 열자마자 이 지점의 상세를 보여준다 */
    public static final String EXTRA_SENSOR_NO = "com.opensrc.cet.extra.RESULT_SENSOR_NO";
    private static final String STATE_CANDIDATES_ONLY = "candidatesOnly";
    private static final String STATE_EXPANDED_SENSORS = "expandedSensors";

    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    private final ExecutorService worker = Executors.newSingleThreadExecutor();
    private final Set<Integer> expandedSensors = new HashSet<>();

    private TextView periodText;
    private MaterialSwitch candidatesSwitch;
    private View progress;
    private View errorBox;
    private TextView errorText;
    private TextView emptyText;
    private LinearLayout list;

    private LocalDate asOfDate;
    private List<SiteSlot<Issue>> slots;
    private boolean candidatesOnly;
    private Integer pendingDetailSensorNo;
    private int loadGeneration;

    public static Intent createIntent(Context context, @Nullable Integer sensorNo) {
        Intent intent = new Intent(context, SiteResultsActivity.class);
        if (sensorNo != null) {
            intent.putExtra(EXTRA_SENSOR_NO, sensorNo.intValue());
        }
        return intent;
    }

    /** "센서 7 · 수업용" / "센서 18 · 연구실" */
    static String siteTitle(int sensorNo) {
        return "센서 " + sensorNo + (SensorMarkers.isCourseSensor(sensorNo) ? " · 수업용" : " · 연구실");
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        EdgeToEdge.enable(this);
        setContentView(R.layout.activity_site_results);
        SystemBars.hideStatusBar(getWindow());
        SystemBars.padForDisplay(findViewById(R.id.results_root), true);

        View back = findViewById(R.id.results_back);
        ActionButtonStyle.apply(back, ActionButtonStyle.Tone.OUTLINE, 14);
        back.setOnClickListener(v -> finish());
        periodText = findViewById(R.id.results_period);
        candidatesSwitch = findViewById(R.id.results_candidates_only);
        progress = findViewById(R.id.results_progress);
        errorBox = findViewById(R.id.results_error);
        errorText = findViewById(R.id.results_error_text);
        emptyText = findViewById(R.id.results_empty);
        list = findViewById(R.id.results_list);
        Button retry = findViewById(R.id.results_retry);
        retry.setTextColor(Color.WHITE);
        retry.setBackgroundTintList(null);
        retry.setStateListAnimator(null);
        ActionButtonStyle.apply(retry, ActionButtonStyle.Tone.PRIMARY, 14);
        retry.setOnClickListener(v -> load());

        if (savedInstanceState != null) {
            candidatesOnly = savedInstanceState.getBoolean(STATE_CANDIDATES_ONLY);
            ArrayList<Integer> savedExpanded = savedInstanceState.getIntegerArrayList(STATE_EXPANDED_SENSORS);
            if (savedExpanded != null) expandedSensors.addAll(savedExpanded);
        } else if (getIntent().hasExtra(EXTRA_SENSOR_NO)) {
            pendingDetailSensorNo = getIntent().getIntExtra(EXTRA_SENSOR_NO, 0);
        }
        candidatesSwitch.setChecked(candidatesOnly);
        candidatesSwitch.setOnCheckedChangeListener((button, checked) -> {
            candidatesOnly = checked;
            renderList();
        });

        load();
    }

    @Override
    protected void onSaveInstanceState(Bundle outState) {
        super.onSaveInstanceState(outState);
        outState.putBoolean(STATE_CANDIDATES_ONLY, candidatesOnly);
        outState.putIntegerArrayList(STATE_EXPANDED_SENSORS, new ArrayList<>(expandedSensors));
    }

    @Override
    protected void onDestroy() {
        worker.shutdownNow();
        super.onDestroy();
    }

    /** AG-1: 조회일 포함 최근 14일 원자료를 받아 ④ 집계를 돌린다 */
    private void load() {
        final int generation = ++loadGeneration;
        final LocalDate date = SiteResults.asOfDate(Instant.now());
        periodText.setText(ResultText.period(date));
        showLoading();
        AppServices.teamDb().getAnalysisInputs(date, result -> onInputs(generation, date, result));
    }

    private void onInputs(int generation, LocalDate date, TeamDbResult<AnalysisInputs> result) {
        if (isFinishing() || isDestroyed() || generation != loadGeneration) {
            return;
        }
        if (!result.ok) {
            showError(result.error.retryable
                    ? "집계 정보를 불러오지 못했어요. 네트워크를 확인하고 다시 시도해 주세요."
                    : "집계 정보를 불러오지 못했어요. (" + result.error.code + ")");
            return;
        }
        final AnalysisInputs inputs = result.data;
        // 기록이 많을 수 있으므로 집계는 백그라운드에서 (NF-4)
        worker.execute(() -> {
            final List<SiteSlot<Issue>> aggregated = SiteResults.aggregate(date, inputs);
            mainHandler.post(() -> {
                if (isFinishing() || isDestroyed() || generation != loadGeneration) {
                    return;
                }
                asOfDate = date;
                slots = aggregated;
                progress.setVisibility(View.GONE);
                renderList();
                if (pendingDetailSensorNo != null) {
                    openDetail(pendingDetailSensorNo);
                    pendingDetailSensorNo = null;
                }
            });
        });
    }

    private void showLoading() {
        progress.setVisibility(View.VISIBLE);
        errorBox.setVisibility(View.GONE);
        emptyText.setVisibility(View.GONE);
        if (slots == null) {
            list.removeAllViews();
        }
    }

    private void showError(String message) {
        progress.setVisibility(View.GONE);
        errorBox.setVisibility(View.VISIBLE);
        errorText.setText(message);
        emptyText.setVisibility(View.GONE);
        list.removeAllViews();
        slots = null;
    }

    private void renderList() {
        if (slots == null) {
            return;
        }
        list.removeAllViews();
        List<SiteResults.SiteGroup> groups = SiteResults.group(slots, candidatesOnly);
        emptyText.setVisibility(groups.isEmpty() ? View.VISIBLE : View.GONE);
        LayoutInflater inflater = LayoutInflater.from(this);
        for (SiteResults.SiteGroup group : groups) {
            list.addView(bindSite(inflater, group));
        }
    }

    private View bindSite(LayoutInflater inflater, SiteResults.SiteGroup group) {
        View card = inflater.inflate(R.layout.item_site_card, list, false);
        ((TextView) card.findViewById(R.id.site_title)).setText(siteTitle(group.sensorNo));
        ((TextView) card.findViewById(R.id.site_summary)).setText("응답 합계 " + group.totalResponses);
        TextView badge = card.findViewById(R.id.site_badge);
        if (group.candidateSlots > 0) {
            badge.setVisibility(View.VISIBLE);
            badge.setText("점검 후보 " + group.candidateSlots);
            styleStatus(badge, Status.CANDIDATE);
        } else {
            badge.setVisibility(View.GONE);
        }

        ViewGroup rows = card.findViewById(R.id.site_slots);
        View header = card.findViewById(R.id.site_header);
        View arrow = card.findViewById(R.id.site_expand_icon);
        updateSiteExpansion(inflater, group, rows, header, arrow);
        header.setOnClickListener(v -> {
            if (!expandedSensors.remove(group.sensorNo)) expandedSensors.add(group.sensorNo);
            updateSiteExpansion(inflater, group, rows, header, arrow);
        });
        View detail = card.findViewById(R.id.site_detail_action);
        ActionButtonStyle.apply(detail, ActionButtonStyle.Tone.OUTLINE, 12);
        detail.setPaddingRelative(dp(this, 8), detail.getPaddingTop(), detail.getPaddingEnd(),
                detail.getPaddingBottom());
        detail.setOnClickListener(v -> openDetail(group.sensorNo));
        return card;
    }

    private void updateSiteExpansion(LayoutInflater inflater, SiteResults.SiteGroup group,
                                     ViewGroup rows, View header, View arrow) {
        boolean expanded = expandedSensors.contains(group.sensorNo);
        if (expanded && rows.getChildCount() == 0) bindSiteSlots(inflater, group, rows);
        rows.setVisibility(expanded ? View.VISIBLE : View.GONE);
        arrow.setRotation(expanded ? 180f : 0f);
        ViewCompat.setStateDescription(header,
                getString(expanded ? R.string.results_site_expanded : R.string.results_site_collapsed));
    }

    private void bindSiteSlots(LayoutInflater inflater, SiteResults.SiteGroup group, ViewGroup rows) {
        for (SiteSlot<Issue> slot : group.slots) {
            View divider = new View(this);
            divider.setBackgroundColor(getColor(R.color.cbnu_line));
            rows.addView(divider, ViewGroup.LayoutParams.MATCH_PARENT, dp(this, 1));
            View row = inflater.inflate(R.layout.item_slot_row, rows, false);
            ((TextView) row.findViewById(R.id.slot_time)).setText(ResultText.slot(slot.slotStartHour));
            TextView status = row.findViewById(R.id.slot_status);
            status.setText(ResultText.status(slot.status));
            styleStatus(status, slot.status);
            ((TextView) row.findViewById(R.id.slot_numbers)).setText(
                    ResultText.responses(slot.responseN) + " · 불편 " + ResultText.rate(slot.discomfortRate));
            TextView issues = row.findViewById(R.id.slot_issues);
            String top = ResultText.topIssues(slot.topIssues);
            issues.setVisibility(top.isEmpty() ? View.GONE : View.VISIBLE);
            issues.setText(top);
            rows.addView(row);
        }
    }

    private void openDetail(int sensorNo) {
        if (slots == null) {
            return;
        }
        SiteResults.SiteGroup group = SiteResults.site(slots, sensorNo);
        if (group != null) {
            SiteDetailSheet.show(this, group, asOfDate);
        }
    }

    static void styleStatus(TextView view, Status status) {
        int bg;
        int fg;
        switch (status) {
            case CANDIDATE:
                bg = R.color.results_blush;
                fg = R.color.results_candidate_text;
                break;
            case NORMAL:
                bg = R.color.results_teal_tint;
                fg = R.color.results_teal;
                break;
            default:
                bg = R.color.results_neutral;
                fg = R.color.cbnu_muted;
                break;
        }
        Context context = view.getContext();
        GradientDrawable shape = new GradientDrawable();
        shape.setColor(context.getColor(bg));
        shape.setCornerRadius(dp(context, 16));
        view.setBackground(shape);
        view.setTextColor(context.getColor(fg));
    }

    static int dp(Context context, float value) {
        return Math.round(TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, value,
                context.getResources().getDisplayMetrics()));
    }
}
