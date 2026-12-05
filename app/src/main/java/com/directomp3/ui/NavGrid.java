package com.directomp3.ui;

import android.content.Context;
import android.util.AttributeSet;
import android.view.View;
import android.view.ViewGroup;

/**
 * Contenedor del menú lateral: coloca los hijos visibles en una cuadrícula de N columnas
 * (1 = lista, 3 = iconos). Los hijos GONE no dejan huecos.
 */
public class NavGrid extends ViewGroup {
    private int columns = 1;
    private int cellHeight;

    public NavGrid(Context c) {
        this(c, null);
    }

    public NavGrid(Context c, AttributeSet a) {
        super(c, a);
        cellHeight = Math.round(52 * c.getResources().getDisplayMetrics().density);
    }

    public void configure(int columns, int cellHeightPx) {
        this.columns = Math.max(1, columns);
        this.cellHeight = cellHeightPx;
        requestLayout();
    }

    @Override
    protected void onMeasure(int widthSpec, int heightSpec) {
        int w = MeasureSpec.getSize(widthSpec);
        int cellW = w / columns;
        int visible = 0;
        for (int i = 0; i < getChildCount(); i++) {
            View ch = getChildAt(i);
            if (ch.getVisibility() == GONE) continue;
            ch.measure(MeasureSpec.makeMeasureSpec(cellW, MeasureSpec.EXACTLY),
                    MeasureSpec.makeMeasureSpec(cellHeight, MeasureSpec.EXACTLY));
            visible++;
        }
        int rows = (visible + columns - 1) / columns;
        setMeasuredDimension(w, rows * cellHeight);
    }

    @Override
    protected void onLayout(boolean changed, int l, int t, int r, int b) {
        int cellW = (r - l) / columns;
        int idx = 0;
        for (int i = 0; i < getChildCount(); i++) {
            View ch = getChildAt(i);
            if (ch.getVisibility() == GONE) continue;
            int col = idx % columns;
            int row = idx / columns;
            ch.layout(col * cellW, row * cellHeight, (col + 1) * cellW, (row + 1) * cellHeight);
            idx++;
        }
    }

    @Override
    protected LayoutParams generateDefaultLayoutParams() {
        return new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT);
    }
}
