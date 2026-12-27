package com.linkvideo.parser;

import android.content.Context;
import android.util.AttributeSet;
import android.widget.LinearLayout;

/** Leave the top of the current page visible even with a long list or a large font. */
public final class SheetPanel extends LinearLayout {
    public SheetPanel(Context context, AttributeSet attrs) {
        super(context, attrs);
    }

    @Override protected void onMeasure(int width, int height) {
        int limit = Math.round(MeasureSpec.getSize(height) * .81f);
        super.onMeasure(width, MeasureSpec.makeMeasureSpec(limit, MeasureSpec.AT_MOST));
    }
}
