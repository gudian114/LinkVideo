package com.linkvideo.parser;

import android.animation.ValueAnimator;
import android.content.Context;
import android.util.AttributeSet;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.ViewGroup;
import android.view.animation.PathInterpolator;
import android.widget.AbsListView;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.SeekBar;

/** A single position drives both the page translation and the dock indicator. */
public final class PageDeck extends FrameLayout {
    static final int HOME = 0, DOWNLOADS = 1, BATCH = 2, SETTINGS = 3;
    private final int slop;
    private final float density;
    private final View[] scrolling = new View[PageMotion.COUNT];
    private MainActivity host;
    private GlassDock dock;
    private ValueAnimator slide;
    private int current;
    private float position;
    private float downX, downY, lastY, pull;
    private boolean horizontal, vertical, blocked;
    private int scrollDistance;
    private long coastUntil;

    public PageDeck(Context context, AttributeSet attrs) {
        super(context, attrs);
        density = getResources().getDisplayMetrics().density;
        slop = ViewConfiguration.get(context).getScaledTouchSlop();
    }

    void attach(MainActivity activity, GlassDock bar, int page) {
        host = activity;
        dock = bar;
        scrolling[HOME] = findViewById(R.id.home_scroll);
        scrolling[DOWNLOADS] = findViewById(R.id.queue_list);
        scrolling[BATCH] = findViewById(R.id.batch_scroll);
        scrolling[SETTINGS] = findViewById(R.id.settings_root);
        for (View target : scrolling) {
            if (target instanceof AbsListView) {
                ((AbsListView) target).setOnScrollListener(new AbsListView.OnScrollListener() {
                    private int previous, top;
                    public void onScrollStateChanged(AbsListView list, int state) { }
                    public void onScroll(AbsListView list, int first, int visible, int total) {
                        if (list.getChildCount() == 0) return;
                        int y = list.getChildAt(0).getTop();
                        scrolled(list, first == previous ? top - y : Integer.compare(first, previous) * list.getHeight());
                        previous = first;
                        top = y;
                    }
                });
            } else {
                target.setOnScrollChangeListener((v, x, y, oldX, oldY) -> {
                    scrolled(v, y - oldY);
                    if (v == scrolling[BATCH]) host.updateBatchScroll();
                });
            }
        }
        current = page;
        bar.attach(this, activity, page);
        move(page);
    }

    private void scrolled(View v, int dy) {
        if (v != scrolling[current] || dy == 0 || horizontal || moving()) return;
        if (dy * scrollDistance < 0) scrollDistance = 0;
        scrollDistance += dy;
        if (!v.canScrollVertically(-1) || scrollDistance < -16 * density) dock.compact(false);
        else if (scrollDistance > 32 * density) dock.compact(true);
        dock.invalidate();
        if (!vertical && android.os.SystemClock.uptimeMillis() < coastUntil
                && Math.abs(dy) > 2 && !v.canScrollVertically(Integer.signum(dy))) {
            coastUntil = 0;
            stretch(-4f * dy);
            postDelayed(rebound, 86);
        }
    }

    private final Runnable rebound = this::release;
    private void release() {
        removeCallbacks(rebound);
        if (pull == 0) return;
        pull = 0;
        getChildAt(current).animate().scaleY(1f).setDuration(PageMotion.REBOUND_MS)
                .setInterpolator(new PathInterpolator(.22f, .8f, .29f, 1.16f))
                .setUpdateListener(a -> dock.invalidate()).start();
    }

    private void stretch(float dy) {
        if (!ValueAnimator.areAnimatorsEnabled() || dy == 0) return;
        View scroll = scrolling[current], page = getChildAt(current);
        boolean shortPage = !scroll.canScrollVertically(1) && !scroll.canScrollVertically(-1);
        if (scroll.canScrollVertically(dy > 0 ? -1 : 1)
                || pull * dy < 0 && Math.abs(dy) >= Math.abs(pull)) {
            release();
            return;
        }
        page.animate().cancel();
        pull += dy;
        int height = page.getHeight();
        page.setPivotY(height * (pull > 0 ? -.2f : 1.2f));
        page.setScaleY(PageMotion.stretch(pull, height, shortPage));
        dock.invalidate();
    }

    private boolean moving() { return slide != null && slide.isRunning(); }

    @Override protected void onSizeChanged(int w, int h, int oldWidth, int oldHeight) {
        super.onSizeChanged(w, h, oldWidth, oldHeight);
        if (dock != null) move(position);
    }

    private void move(float value) {
        position = value;
        for (int i = 0; i < getChildCount(); i++) {
            View page = getChildAt(i);
            page.setTranslationX((i - value) * getWidth());
            page.setVisibility(Math.abs(i - value) < 1 ? VISIBLE : INVISIBLE);
            page.setImportantForAccessibility(i == current ? IMPORTANT_FOR_ACCESSIBILITY_AUTO
                    : IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS);
        }
        dock.position(value);
    }

    void go(int target) {
        release();
        coastUntil = 0;
        scrollDistance = 0;
        if (slide != null) slide.cancel();
        if (current != target) dock.select(target);
        current = target;
        float distance = Math.abs(target - position);
        if (!ValueAnimator.areAnimatorsEnabled() || distance < .001f || !isLaidOut()) {
            move(target);
            return;
        }
        slide = ValueAnimator.ofFloat(position, target);
        slide.setDuration(PageMotion.duration(distance));
        slide.setInterpolator(distance > 1.1f ? new PathInterpolator(.32f,.325f,.41f,1)
                : distance < .94f ? new PathInterpolator(.18f,.64f,.22f,1)
                : new PathInterpolator(.44f,.325f,.26f,1));
        slide.addUpdateListener(a -> move((float) a.getAnimatedValue()));
        slide.start();
    }

    private boolean editing(View view, float x, float y) {
        if (view instanceof EditText || view instanceof SeekBar) return true;
        if (!(view instanceof ViewGroup)) return false;
        ViewGroup group = (ViewGroup) view;
        for (int i = group.getChildCount() - 1; i >= 0; i--) {
            View child = group.getChildAt(i);
            float xx = x + view.getScrollX() - child.getX(), yy = y + view.getScrollY() - child.getY();
            if (child.getVisibility() == VISIBLE && xx >= 0 && yy >= 0 && xx < child.getWidth() && yy < child.getHeight()
                    && editing(child, xx, yy)) return true;
        }
        return false;
    }

    @Override public boolean dispatchTouchEvent(MotionEvent e) {
        int action = e.getActionMasked();
        float x = e.getX(), y = e.getY();
        if (action == MotionEvent.ACTION_DOWN) {
            release();
            horizontal = vertical = false;
            downX = x;
            downY = lastY = y;
            coastUntil = 0;
            blocked = moving() || editing(getChildAt(current), x, y);
        }
        if (action == MotionEvent.ACTION_POINTER_DOWN) {
            if (horizontal) go(current);
            horizontal = vertical = false;
            blocked = true;
            release();
        }
        if (!blocked && action == MotionEvent.ACTION_MOVE) {
            float dx = x - downX, dy = y - downY;
            if (!horizontal && !vertical && Math.max(Math.abs(dx), Math.abs(dy)) > slop) {
                vertical = Math.abs(dy) >= Math.abs(dx);
                horizontal = !vertical && !host.selecting() && downX > 22 * density && downX < getWidth() - 22 * density;
                if (horizontal) {
                    MotionEvent cancel = MotionEvent.obtain(e);
                    cancel.setAction(MotionEvent.ACTION_CANCEL);
                    super.dispatchTouchEvent(cancel);
                    cancel.recycle();
                }
            }
            if (vertical) stretch(y - lastY);
            lastY = y;
            if (horizontal) move(PageMotion.drag(current, dx, getWidth()));
        }
        boolean end = action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL;
        if (horizontal) {
            if (end) {
                horizontal = false;
                host.navigate(action == MotionEvent.ACTION_CANCEL ? current :
                        PageMotion.destination(current, x - downX, getWidth(), e.getEventTime() - e.getDownTime()));
            }
            return true;
        }
        if (end) {
            if (vertical && pull == 0 && action == MotionEvent.ACTION_UP) coastUntil = e.getEventTime() + 850;
            vertical = false;
            release();
        }
        return super.dispatchTouchEvent(e) || action == MotionEvent.ACTION_DOWN;
    }

    @Override protected void onDetachedFromWindow() {
        if (slide != null) slide.cancel();
        removeCallbacks(rebound);
        super.onDetachedFromWindow();
    }
}
