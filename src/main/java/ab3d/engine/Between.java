package ab3d.engine;

import ab3d.data.GameObject;
import ab3d.data.Level;

/**
 * Where everything is drawn between two passes of the game.
 *
 * The game thinks some sixteen times a second and the screen is drawn sixty, so
 * things are shown on their way from where the last pass found them to where it
 * left them. Only the drawing sees this: the places are put back straight after.
 */
final class Between {

    /** Further than this in one pass is a jump, not a move. */
    private static final int JUMP = 400;

    private final Level lv;
    private final int[] wasX, wasZ, wasHeight, wasZone, wasType;
    private final int[] keptX, keptZ, keptHeight, keptZone;

    Between(Level level) {
        this.lv = level;
        int n = level.objects.size();
        wasX = new int[n];
        wasZ = new int[n];
        wasHeight = new int[n];
        wasZone = new int[n];
        wasType = new int[n];
        keptX = new int[n];
        keptZ = new int[n];
        keptHeight = new int[n];
        keptZone = new int[n];
        java.util.Arrays.fill(wasZone, -1);
    }

    /** Remembers where things are, before a pass moves them. */
    void remember() {
        for (int i = 0; i < wasX.length; i++) {
            GameObject o = lv.objects.get(i);
            int point = o.pointIndex;
            if (point < 0 || point >= lv.objectPointX.length) {
                wasZone[i] = -1;
                continue;
            }
            wasX[i] = lv.objectPointX[point];
            wasZ[i] = lv.objectPointZ[point];
            wasHeight[i] = o.height;
            wasZone[i] = o.zone;
            wasType[i] = typeOf(i);
        }
    }

    private int typeOf(int i) {
        return lv.data.u8(lv.ptrObjects + i * GameObject.SIZE + Obj.TYPE);
    }

    /** @param part how far into the pass to show, from nought to one */
    void show(double part) {
        for (int i = 0; i < wasX.length; i++) {
            GameObject o = lv.objects.get(i);
            int point = o.pointIndex;
            if (point < 0 || point >= lv.objectPointX.length) {
                continue;
            }
            keptX[i] = lv.objectPointX[point];
            keptZ[i] = lv.objectPointZ[point];
            keptHeight[i] = o.height;
            keptZone[i] = o.zone;
            if (wasZone[i] < 0 || o.zone < 0 || wasType[i] != typeOf(i)
                    || Math.abs(keptX[i] - wasX[i]) > JUMP
                    || Math.abs(keptZ[i] - wasZ[i]) > JUMP) {
                continue;
            }
            lv.objectPointX[point] = between(wasX[i], keptX[i], part);
            lv.objectPointZ[point] = between(wasZ[i], keptZ[i], part);
            o.height = between(wasHeight[i], keptHeight[i], part);
            if (part < 0.5) {
                o.zone = wasZone[i];
            }
        }
    }

    private static int between(int from, int to, double part) {
        return (int) Math.round(from + (to - from) * part);
    }

    void putBack() {
        for (int i = 0; i < wasX.length; i++) {
            GameObject o = lv.objects.get(i);
            int point = o.pointIndex;
            if (point < 0 || point >= lv.objectPointX.length) {
                continue;
            }
            lv.objectPointX[point] = keptX[i];
            lv.objectPointZ[point] = keptZ[i];
            o.height = keptHeight[i];
            o.zone = keptZone[i];
        }
    }
}
