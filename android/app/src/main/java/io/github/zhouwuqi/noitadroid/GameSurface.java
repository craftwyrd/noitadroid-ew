package io.github.zhouwuqi.noitadroid;

import android.content.Context;
import android.graphics.Matrix;
import android.graphics.Point;
import android.view.MotionEvent;

import org.libsdl.app.SDLSurface;

/**
 * SDL's view of the game, with a picture of the resolution chosen in Perf: the surface's buffer is smaller than the
 * view, and Android scales it up. SDL takes positions in the buffer's pixels, so events are scaled down to them.
 */
final class GameSurface extends SDLSurface {
    private final int height;
    private volatile float scale = 1;

    GameSurface(Context c) {
        super(c);
        height = Perf.height(c);
    }

    /** Buffer pixels per view pixel. */
    float scale() {
        return scale;
    }

    /** The whole display at this scale, for the game's display mode (runtime/gles.c); null at the display's own. */
    String displaySize() {
        if (scale == 1) return null;
        Point p = new Point();
        mDisplay.getRealSize(p);
        return Math.round(Math.max(p.x, p.y) * scale) + "x" + Math.round(Math.min(p.x, p.y) * scale);
    }

    // SurfaceView would shrink to the fixed size in SDL's layout.
    @Override
    protected void onMeasure(int widthSpec, int heightSpec) {
        setMeasuredDimension(getDefaultSize(0, widthSpec), getDefaultSize(0, heightSpec));
    }

    @Override
    protected void onSizeChanged(int w, int h, int oldW, int oldH) {
        super.onSizeChanged(w, h, oldW, oldH);
        Point p = new Point();
        mDisplay.getRealSize(p);
        int real = Math.min(p.x, p.y);
        if (height == Perf.NATIVE || height >= real || w <= 0 || h <= 0) return;
        scale = (float) height / real;
        getHolder().setFixedSize(Math.max(1, Math.round(w * scale)), Math.max(1, Math.round(h * scale)));
    }

    @Override
    public boolean dispatchTouchEvent(MotionEvent ev) {
        if (scale == 1) return super.dispatchTouchEvent(ev);
        MotionEvent e = scaled(ev);
        boolean used = super.dispatchTouchEvent(e);
        e.recycle();
        return used;
    }

    @Override
    public boolean dispatchGenericMotionEvent(MotionEvent ev) {
        if (scale == 1 || (ev.getSource() & android.view.InputDevice.SOURCE_CLASS_POINTER) == 0) {
            return super.dispatchGenericMotionEvent(ev);  // sticks have no position
        }
        MotionEvent e = scaled(ev);
        boolean used = super.dispatchGenericMotionEvent(e);
        e.recycle();
        return used;
    }

    private MotionEvent scaled(MotionEvent ev) {
        MotionEvent e = MotionEvent.obtain(ev);
        Matrix m = new Matrix();
        m.setScale(scale, scale);
        e.transform(m);
        return e;
    }
}
