package com.example.launcher;

import android.content.Context;
import android.view.MotionEvent;
import android.widget.HorizontalScrollView;

/** 1ページずつ止まる横スクロール */
class Pager extends HorizontalScrollView {
    private int startPage;

    Pager(Context c) {
        super(c);
        setHorizontalScrollBarEnabled(false);
        setOverScrollMode(OVER_SCROLL_NEVER);
    }

    int page() {
        return getWidth() == 0 ? 0 : Math.round((float) getScrollX() / getWidth());
    }

    @Override public boolean onInterceptTouchEvent(MotionEvent e) {
        if (e.getAction() == MotionEvent.ACTION_DOWN) startPage = page();
        return super.onInterceptTouchEvent(e);
    }

    @Override public boolean onTouchEvent(MotionEvent e) {
        int a = e.getAction();
        if (a == MotionEvent.ACTION_DOWN) startPage = page();
        if (a != MotionEvent.ACTION_UP && a != MotionEvent.ACTION_CANCEL)
            return super.onTouchEvent(e);
        MotionEvent cancel = MotionEvent.obtain(e);
        cancel.setAction(MotionEvent.ACTION_CANCEL);
        super.onTouchEvent(cancel); // 標準の慣性スクロールを止める
        cancel.recycle();
        int moved = getScrollX() - startPage * getWidth();
        int target = startPage;
        if (moved > getWidth() / 6) target++;
        if (moved < -getWidth() / 6) target--;
        smoothScrollTo(target * getWidth(), 0);
        return true;
    }
}
