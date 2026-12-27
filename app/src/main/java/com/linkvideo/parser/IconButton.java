package com.linkvideo.parser;

import android.content.Context;
import android.graphics.drawable.Drawable;
import android.util.AttributeSet;
import android.widget.Button;

/** Center the icon and label together in a wide button. */
public final class IconButton extends Button {
    private final int inset;

    public IconButton(Context context, AttributeSet attrs) {
        super(context, attrs);
        inset = getPaddingStart();
    }

    @Override protected void onMeasure(int width, int height) {
        Drawable icon = getCompoundDrawablesRelative()[0];
        int padding = inset;
        if (icon != null && MeasureSpec.getMode(width) == MeasureSpec.EXACTLY) {
            int content = icon.getBounds().width() + getCompoundDrawablePadding()
                    + (int) Math.ceil(getPaint().measureText(getText(), 0, length()));
            padding = Math.max(inset, (MeasureSpec.getSize(width) - content) / 2);
        }
        if (getPaddingStart() != padding) {
            setPaddingRelative(padding, getPaddingTop(), padding, getPaddingBottom());
        }
        super.onMeasure(width, height);
    }
}
