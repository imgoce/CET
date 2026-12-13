package com.opensrc.cet;

import static androidx.test.espresso.Espresso.onView;
import static androidx.test.espresso.action.ViewActions.click;
import static androidx.test.espresso.assertion.ViewAssertions.matches;
import static androidx.test.espresso.matcher.ViewMatchers.isDisplayed;
import static androidx.test.espresso.matcher.ViewMatchers.withContentDescription;
import static androidx.test.espresso.matcher.ViewMatchers.withText;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import android.content.Context;
import android.content.Intent;
import android.view.View;
import android.widget.LinearLayout;
import androidx.test.core.app.ActivityScenario;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import org.junit.Test;
import org.junit.runner.RunWith;

@RunWith(AndroidJUnit4.class)
public class BoardFiltersTest {
    @Test
    public void showsAllFiltersBeforeAndAfterChoosingAnIssue() {
        Context context = InstrumentationRegistry.getInstrumentation().getTargetContext();
        Intent intent = new Intent(context, MainActivity.class).putExtra("uiReview", true);

        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(intent)) {
            scenario.onActivity(MainActivity::openBoard);
            assertFilters(scenario, "전체");

            onView(withContentDescription("불편 유형 · 전체")).perform(click());
            onView(withText("그늘 없음")).perform(click());
            assertFilters(scenario, "그늘 없음");
        }
    }

    private static void assertFilters(ActivityScenario<MainActivity> scenario, String issue) {
        List<String> expected = Arrays.asList(
                "센서 선택 · 전체", "수집 시간대 · 전체", "불편 유형 · " + issue, "정렬 · 최신순");
        for (String label : expected) {
            onView(withContentDescription(label)).check(matches(isDisplayed()));
        }
        scenario.onActivity(activity -> {
            LinearLayout row = activity.findViewById(R.id.page_controls);
            List<String> actual = new ArrayList<>();
            for (int i = 0; i < row.getChildCount(); i++) {
                View filter = row.getChildAt(i);
                CharSequence description = filter.getContentDescription();
                if (description != null) {
                    actual.add(description.toString());
                    assertTrue(description + " is clipped by the filter row",
                            filter.getHeight() >= filter.getMinimumHeight());
                }
            }
            assertEquals(expected, actual);
        });
    }
}
