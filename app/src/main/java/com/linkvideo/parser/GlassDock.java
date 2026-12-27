package com.linkvideo.parser;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RadialGradient;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.util.AttributeSet;
import android.view.View;
import android.view.animation.PathInterpolator;
import android.widget.LinearLayout;

import androidx.core.graphics.ColorUtils;

/** One continuous indicator, with a second clipped pass for the ink inside it. */
public final class GlassDock extends LinearLayout {
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
    private final RectF full = new RectF();
    private final RectF bounds = new RectF(), capsule = new RectF();
    private final Path clip = new Path();
    private final String[] labels = new String[PageMotion.COUNT];
    private final Drawable[][] icons = new Drawable[2][PageMotion.COUNT];
    private final float dp;
    private final int accent, onAccent, ink;
    private final boolean light;
    private float page, shrink, glow;
    private ValueAnimator compactAnim, glint;
    private boolean compact;
    private Shader surface, gleam;
    private PageDeck deck;
    private Bitmap sample;
    private Canvas glass;

    public GlassDock(Context context, AttributeSet attrs) {
        super(context, attrs);
        setWillNotDraw(false);
        setOrientation(HORIZONTAL);
        dp = getResources().getDisplayMetrics().density;
        accent = context.getColor(R.color.accent);
        onAccent = context.getColor(R.color.on_accent);
        ink = context.getColor(R.color.text_primary);
        light = getResources().getBoolean(R.bool.light_bars);
        paint.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        paint.setTextSize(15 * dp);
        paint.setTextAlign(Paint.Align.CENTER);
    }

    void attach(PageDeck deck, MainActivity host, int initial) {
        this.deck = deck;
        int[] ids = {R.drawable.ic_lv_house, R.drawable.ic_lv_download, R.drawable.ic_lv_layers, R.drawable.ic_settings};
        int[] text = {R.string.tab_home, R.string.tab_download, R.string.tab_batch, R.string.settings};
        int[] descriptions = {R.string.tab_home, R.string.downloads_title, R.string.batch_parse, R.string.settings};
        for (int i = 0; i < ids.length; i++) {
            labels[i] = host.getString(text[i]);
            for (int pass = 0; pass < 2; pass++) {
                Drawable icon = host.getDrawable(ids[i]).mutate();
                icon.setTint(pass == 0 ? ink : onAccent);
                icons[pass][i] = icon;
            }
            int index = i;
            View button = new View(host);
            button.setContentDescription(host.getString(descriptions[i]));
            button.setFocusable(true);
            button.setSelected(i == initial);
            button.setOnClickListener(v -> host.navigate(index));
            addView(button, new LayoutParams(0, LayoutParams.MATCH_PARENT, 1));
        }
    }

    void position(float offset) {
        page = offset;
        invalidate();
    }

    void select(int index) {
        for (int i = 0; i < getChildCount(); i++) getChildAt(i).setSelected(i == index);
        compact(false);
        if (glint != null) glint.cancel();
        if (!ValueAnimator.areAnimatorsEnabled()) { glow = 0; return; }
        final float from = glow;
        glint = ValueAnimator.ofFloat(0, 1);
        glint.setInterpolator(null);
        glint.setDuration(PageMotion.GLINT_MS);
        glint.addUpdateListener(a -> {
            float t = (float) a.getAnimatedValue();
            float fade = Math.max(0f, (t - .21f) / .79f);
            glow = t < .21f ? from + (.82f - from) * (1 - (1 - t / .21f) * (1 - t / .21f))
                    : .82f * (1 - fade) * (1 - fade);
            invalidate();
        });
        glint.start();
    }

    void compact(boolean value) {
        if (compact == value) return;
        compact = value;
        if (compactAnim != null) compactAnim.cancel();
        compactAnim = ValueAnimator.ofFloat(shrink, value ? 1 : 0);
        compactAnim.setDuration(280);
        compactAnim.setInterpolator(new PathInterpolator(.2f, .8f, .27f, 1));
        compactAnim.addUpdateListener(a -> {
            shrink = (float) a.getAnimatedValue();
            updateTargets();
            invalidate();
        });
        compactAnim.start();
    }

    private void updateTargets() {
        for (int i = 0; i < getChildCount(); i++) {
            View target = getChildAt(i);
            target.setScaleX(1 - .24f * shrink);
            target.setTranslationX((1.5f - i) * getWidth() * .06f * shrink);
        }
    }

    @Override protected void onSizeChanged(int w, int h, int oldW, int oldH) {
        super.onSizeChanged(w,h,oldW,oldH);
        if (w == 0 || h == 0) return;
        updateTargets();
        full.set(0, 0, w, h);
        int[] colors = light ? new int[]{0xe0ffffff,0x7beffbfc,0x80effbfc,0xcdddebed}
                : new int[]{0x9f597076,0x51192d32,0x54192d32,0x96415a61};
        surface = new LinearGradient(0,0,0,h,colors,new float[]{0,.17f,.83f,1},Shader.TileMode.CLAMP);
        gleam = new RadialGradient(0,0,52*dp,0xc5ffffff,0x00ffffff,Shader.TileMode.CLAMP);
        // A narrow, downsampled strip gives the lens its soft focus without copying a full frame.
        sample = Bitmap.createBitmap(Math.max(1,w/4), Math.max(1,h/4), Bitmap.Config.ARGB_8888);
        glass = new Canvas(sample);
    }

    private void backdrop(Canvas canvas) {
        float w = getWidth(), h = getHeight();
        sample.eraseColor(getContext().getColor(R.color.page_background));
        glass.save();
        glass.scale(sample.getWidth() / w, sample.getHeight() / h);
        glass.translate(deck.getLeft() - getLeft(), deck.getTop() - getTop());
        deck.draw(glass);
        glass.restore();
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(Color.WHITE);
        canvas.drawBitmap(sample, null, full, paint);
        canvas.save();
        canvas.clipOutRect(bounds.left+4*dp,bounds.top+4*dp,bounds.right-4*dp,bounds.bottom-4*dp);
        canvas.scale(1.035f,1.16f,w/2,h/2);
        canvas.drawBitmap(sample,null,full,paint);
        canvas.restore();
        paint.setShader(surface);
        canvas.drawPaint(paint);
        paint.setShader(null);
    }

    @Override protected void onDraw(Canvas canvas) {
        float w = getWidth(), y = getHeight()/2f, inset = .12f * shrink * w + dp;
        float r = y - dp - 2 * dp * shrink;
        bounds.set(inset, y-r, w-inset, y+r);
        clip.reset();
        clip.addRoundRect(bounds,r,r,Path.Direction.CW);
        canvas.save();
        canvas.clipPath(clip);
        backdrop(canvas);
        float slot = (bounds.width()-16*dp)/4;
        float cx = w/2 + slot*(page-1.5f);
        float half = Math.min(slot/2+3*dp, 48*dp) * (1-shrink) + 21*dp*shrink;
        capsule.set(cx-half,y-21*dp,cx+half,y+21*dp);
        drawItems(canvas,slot,y,0);
        paint.setColor(accent);
        canvas.drawRoundRect(capsule,21*dp,21*dp,paint);
        if (glow > 0) {
            canvas.save();
            canvas.translate(cx, bounds.top);
            canvas.scale(1,.48f);
            paint.setShader(gleam);
            paint.setAlpha(Math.round(glow*255));
            canvas.drawCircle(0,0,52*dp,paint);
            paint.setShader(null);
            canvas.restore();
        }
        clip.reset();
        clip.addRoundRect(capsule,21*dp,21*dp,Path.Direction.CW);
        canvas.clipPath(clip);
        drawItems(canvas,slot,y,1);
        canvas.restore();
        paint.setColor(light ? 0x55113b42 : 0x68d7ffff);
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(dp);
        canvas.drawRoundRect(bounds,r,r,paint);
    }

    private void drawItems(Canvas canvas, float slot, float y, int pass) {
        int color = pass == 0 ? ink : onAccent;
        for (int i = 0; i < labels.length; i++) {
            float reveal = Math.max(0,1 - Math.abs(page-i)*1.9f) * (1-shrink);
            float center = getWidth()/2f + slot*(i-1.5f);
            float width = Math.min(paint.measureText(labels[i]), Math.max(0,slot-33*dp));
            float x = center - (width + 6*dp)*.5f*reveal;
            int size = Math.round(dp*(getChildAt(i).isPressed() ? 10 : 11.5f));
            Drawable icon = icons[pass][i];
            icon.setBounds(Math.round(x)-size,Math.round(y)-size,Math.round(x)+size,Math.round(y)+size);
            icon.draw(canvas);
            if (reveal > 0 && width > 0) {
                paint.setColor(ColorUtils.setAlphaComponent(color,Math.round(reveal*255)));
                paint.setTextScaleX(Math.min(1f,width/paint.measureText(labels[i])));
                canvas.drawText(labels[i],center+14*dp,y-(paint.ascent()+paint.descent())/2,paint);
                paint.setTextScaleX(1f);
            }
        }
    }

    @Override protected void onDetachedFromWindow() {
        if (glint != null) glint.cancel();
        if (compactAnim != null) compactAnim.cancel();
        super.onDetachedFromWindow();
    }
}
