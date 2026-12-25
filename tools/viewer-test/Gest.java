import android.os.SystemClock;
import android.view.InputEvent;
import android.view.MotionEvent;
import java.lang.reflect.Method;
/** Fingers for the test phone, with exact times: t x y (tap) | w ms | s x1 y1 x2 y2 ms (swipe) | p cx cy from to ms (two fingers, that far apart). */
public class Gest {
    static Object im; static Method inject;
    static void send(long down, int action, float[][] at) throws Exception {
        MotionEvent.PointerProperties[] pp = new MotionEvent.PointerProperties[at.length]; MotionEvent.PointerCoords[] pc = new MotionEvent.PointerCoords[at.length];
        for (int i = 0; i < at.length; i++) { pp[i] = new MotionEvent.PointerProperties(); pp[i].id = i; pp[i].toolType = MotionEvent.TOOL_TYPE_FINGER; pc[i] = new MotionEvent.PointerCoords(); pc[i].x = at[i][0]; pc[i].y = at[i][1]; pc[i].pressure = 1; pc[i].size = 1; }
        inject.invoke(im, MotionEvent.obtain(down, SystemClock.uptimeMillis(), action, at.length, pp, pc, 0, 0, 1, 1, 1, 0, 0x1002, 0), 0);
    }
    public static void main(String[] a) throws Exception {
        Class<?> c = Class.forName("android.hardware.input.InputManagerGlobal"); im = c.getMethod("getInstance").invoke(null); inject = c.getMethod("injectInputEvent", InputEvent.class, int.class);
        for (int i = 0; i < a.length; ) {
            String k = a[i++]; long d = SystemClock.uptimeMillis();
            if (k.equals("w")) { Thread.sleep(Long.parseLong(a[i++])); continue; }
            float[] v = new float[k.equals("t") ? 2 : 5]; for (int j = 0; j < v.length; j++) v[j] = Float.parseFloat(a[i++]);
            if (k.equals("t")) { float[][] p = {{v[0], v[1]}}; send(d, 0, p); Thread.sleep(50); send(d, 1, p); continue; }
            int n = Math.max(2, (int) (v[4] / 10));
            if (k.equals("s")) { send(d, 0, new float[][]{{v[0], v[1]}}); for (int j = 1; j <= n; j++) { Thread.sleep(10); send(d, 2, new float[][]{{v[0] + (v[2] - v[0]) * j / n, v[1] + (v[3] - v[1]) * j / n}}); } send(d, 1, new float[][]{{v[2], v[3]}}); }
            if (k.equals("p")) { float h = v[2] / 2; send(d, 0, new float[][]{{v[0] - h, v[1]}}); send(d, 5 | 1 << 8, new float[][]{{v[0] - h, v[1]}, {v[0] + h, v[1]}});
                for (int j = 1; j <= n; j++) { Thread.sleep(10); h = (v[2] + (v[3] - v[2]) * j / n) / 2; send(d, 2, new float[][]{{v[0] - h, v[1]}, {v[0] + h, v[1]}}); }
                send(d, 6 | 1 << 8, new float[][]{{v[0] - h, v[1]}, {v[0] + h, v[1]}}); send(d, 1, new float[][]{{v[0] - h, v[1]}}); }
        }
    }
}
