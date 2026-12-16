package com.directomp3.ui;

import android.content.Context;
import android.graphics.Rect;
import android.util.AttributeSet;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.View;
import android.view.inputmethod.InputMethodManager;

import androidx.appcompat.widget.AppCompatEditText;

/**
 * Campo de texto para D-pad: al pasar por él no se activa el cursor ni el teclado y las
 * flechas siguen moviendo el foco (no recorren el texto). OK o un toque empiezan a editar.
 */
public class PassThroughEditText extends AppCompatEditText {

    private boolean editing = false;
    private Runnable onEditStartListener;
    private Runnable onEditStopListener;

    public void setOnEditStartListener(Runnable listener) {
        this.onEditStartListener = listener;
    }

    public void setOnEditStopListener(Runnable listener) {
        this.onEditStopListener = listener;
    }

    public PassThroughEditText(Context context) {
        super(context);
        init();
    }

    public PassThroughEditText(Context context, AttributeSet attrs) {
        super(context, attrs);
        init();
    }

    public PassThroughEditText(Context context, AttributeSet attrs, int defStyleAttr) {
        super(context, attrs, defStyleAttr);
        init();
    }

    private void init() {
        setShowSoftInputOnFocus(false);
        setCursorVisible(false);
    }

    public boolean isEditing() {
        return editing;
    }

    public void startEditing() {
        editing = true;
        setCursorVisible(true);
        if (getText() != null) setSelection(getText().length());
        InputMethodManager imm = (InputMethodManager) getContext().getSystemService(Context.INPUT_METHOD_SERVICE);
        if (imm != null) imm.showSoftInput(this, InputMethodManager.SHOW_IMPLICIT);
        if (onEditStartListener != null) onEditStartListener.run();
    }

    public void stopEditing() {
        boolean wasEditing = editing;
        editing = false;
        setCursorVisible(false);
        InputMethodManager imm = (InputMethodManager) getContext().getSystemService(Context.INPUT_METHOD_SERVICE);
        if (imm != null) imm.hideSoftInputFromWindow(getWindowToken(), 0);
        if (wasEditing && onEditStopListener != null) onEditStopListener.run();
    }

    @Override
    public boolean onKeyDown(int keyCode, KeyEvent event) {
        if (!editing) {
            int dir = -1;
            switch (keyCode) {
                case KeyEvent.KEYCODE_DPAD_LEFT: dir = View.FOCUS_LEFT; break;
                case KeyEvent.KEYCODE_DPAD_RIGHT: dir = View.FOCUS_RIGHT; break;
                case KeyEvent.KEYCODE_DPAD_UP: dir = View.FOCUS_UP; break;
                case KeyEvent.KEYCODE_DPAD_DOWN: dir = View.FOCUS_DOWN; break;
                case KeyEvent.KEYCODE_DPAD_CENTER:
                case KeyEvent.KEYCODE_ENTER:
                case KeyEvent.KEYCODE_NUMPAD_ENTER:
                    startEditing();
                    return true;
                default:
                    break;
            }
            if (dir != -1) {
                View next = focusSearch(dir);
                if (next != null) next.requestFocus(dir);
                return true;
            }
        }
        return super.onKeyDown(keyCode, event);
    }

    @Override
    public boolean onKeyPreIme(int keyCode, KeyEvent event) {
        if (keyCode == KeyEvent.KEYCODE_BACK && event.getAction() == KeyEvent.ACTION_UP && editing) {
            editing = false;
            setCursorVisible(false);
            if (onEditStopListener != null) onEditStopListener.run();
        }
        return super.onKeyPreIme(keyCode, event);
    }

    @Override
    public boolean onTouchEvent(MotionEvent event) {
        if (event.getAction() == MotionEvent.ACTION_UP && !editing) {
            requestFocus();
            startEditing();
        }
        return super.onTouchEvent(event);
    }

    @Override
    protected void onFocusChanged(boolean focused, int direction, Rect previouslyFocusedRect) {
        super.onFocusChanged(focused, direction, previouslyFocusedRect);
        if (!focused) {
            boolean wasEditing = editing;
            editing = false;
            setCursorVisible(false);
            if (wasEditing && onEditStopListener != null) onEditStopListener.run();
        }
    }
}
